package ru.yandex.practicum.mymarket.purchase.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.repository.CartItemRepository;
import ru.yandex.practicum.mymarket.cart.model.CartItem;
import ru.yandex.practicum.mymarket.cart.service.CartLock;
import ru.yandex.practicum.mymarket.common.AmountLimitException;
import ru.yandex.practicum.mymarket.common.Money;
import ru.yandex.practicum.mymarket.item.model.Item;
import ru.yandex.practicum.mymarket.item.repository.ItemRepository;
import ru.yandex.practicum.mymarket.order.model.Order;
import ru.yandex.practicum.mymarket.order.model.OrderItem;
import ru.yandex.practicum.mymarket.order.repository.OrderItemRepository;
import ru.yandex.practicum.mymarket.order.repository.OrderRepository;
import ru.yandex.practicum.mymarket.payment.PaymentGateway;

@Service
public class PurchaseService {
    private final String instanceId = java.util.UUID.randomUUID().toString();
    private final CartItemRepository carts;
    private final ItemRepository items;
    private final OrderRepository orders;
    private final OrderItemRepository lines;
    private final CartLock lock;
    private final PaymentGateway payments;
    public PurchaseService(CartItemRepository carts, ItemRepository items, OrderRepository orders,
                           OrderItemRepository lines, CartLock lock, PaymentGateway payments) {
        this.carts = carts; this.items = items; this.orders = orders; this.lines = lines; this.lock = lock; this.payments = payments;
    }
    @Transactional
    public Mono<Long> purchase() {
        return lock.acquire().then(carts.findAllByOrderByIdAsc().collectList()).flatMap(cart -> {
            if (cart.isEmpty()) return Mono.empty();
            return items.findAllById(cart.stream().map(CartItem::getItemId).toList()).collectMap(Item::getId)
                    .flatMap(byId -> Mono.fromCallable(() -> {
                        if (byId.size() != cart.size()) throw new IllegalStateException("Товар корзины не найден");
                        List<OrderItem> snapshot = cart.stream().map(line -> {
                            Item item = byId.get(line.getItemId());
                            return new OrderItem(0, item.getId(), item.getTitle(), item.getImgPath(),
                                    item.getPrice(), line.getQuantity());
                        }).toList();
                        Money.total(snapshot.stream().map(line -> Money.cost(line.getPrice(), line.getQuantity())).toList());
                        return snapshot;
                    }).onErrorMap(ArithmeticException.class, AmountLimitException::new))
                    .flatMap(snapshot -> lock.revision().flatMap(revision -> {
                        long amount = Money.total(snapshot.stream()
                                .map(line -> Money.cost(line.getPrice(), line.getQuantity())).toList());
                        return payments.pay(instanceId + ":cart-" + revision, amount)
                                .then(orders.save(new Order(LocalDateTime.now())).flatMap(order ->
                                        reactor.core.publisher.Flux.fromIterable(snapshot)
                                                .concatMap(line -> lines.save(new OrderItem(order.getId(),
                                                        line.getItemId(), line.getTitle(), line.getImgPath(),
                                                        line.getPrice(), line.getQuantity())))
                                                .then(carts.deleteAll(cart)).thenReturn(order.getId())));
                    }));
        });
    }
}
