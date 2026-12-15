package ru.yandex.practicum.mymarket.purchase.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.model.CartItem;
import ru.yandex.practicum.mymarket.cart.repository.CartItemRepository;
import ru.yandex.practicum.mymarket.cart.service.CartLock;
import ru.yandex.practicum.mymarket.common.AmountLimitException;
import ru.yandex.practicum.mymarket.common.Money;
import ru.yandex.practicum.mymarket.item.model.Item;
import ru.yandex.practicum.mymarket.item.repository.ItemRepository;
import ru.yandex.practicum.mymarket.order.model.Order;
import ru.yandex.practicum.mymarket.order.model.OrderItem;
import ru.yandex.practicum.mymarket.order.repository.OrderItemRepository;
import ru.yandex.practicum.mymarket.order.repository.OrderRepository;
import ru.yandex.practicum.mymarket.payment.PaymentFailure;
import ru.yandex.practicum.mymarket.payment.PaymentGateway;
import ru.yandex.practicum.mymarket.payment.PaymentDeclined;
import ru.yandex.practicum.mymarket.purchase.model.CheckoutAttempt;
import ru.yandex.practicum.mymarket.purchase.model.CheckoutAttemptItem;
import ru.yandex.practicum.mymarket.purchase.repository.CheckoutAttemptItemRepository;
import ru.yandex.practicum.mymarket.purchase.repository.CheckoutAttemptRepository;

@Service
public class PurchaseService {
    private final CartItemRepository carts;
    private final ItemRepository items;
    private final OrderRepository orders;
    private final OrderItemRepository orderItems;
    private final CartLock lock;
    private final PaymentGateway payments;
    private final CheckoutAttemptRepository attempts;
    private final CheckoutAttemptItemRepository attemptItems;
    private final TransactionalOperator transactions;

    public PurchaseService(CartItemRepository carts, ItemRepository items, OrderRepository orders,
            OrderItemRepository orderItems, CartLock lock, PaymentGateway payments,
            CheckoutAttemptRepository attempts, CheckoutAttemptItemRepository attemptItems,
            TransactionalOperator transactions) {
        this.carts = carts;
        this.items = items;
        this.orders = orders;
        this.orderItems = orderItems;
        this.lock = lock;
        this.payments = payments;
        this.attempts = attempts;
        this.attemptItems = attemptItems;
        this.transactions = transactions;
    }

    /** A pending payment is reconciled before any new debit. The external call is outside the DB transaction. */
    public Mono<Long> purchase() {
        return attempts.findFirstByOrderByIdAsc()
                .flatMap(this::reconcile)
                .switchIfEmpty(Mono.defer(() -> transactions.transactional(prepare())
                        .flatMap(attempt -> payments.pay(attempt.getPaymentKey(), attempt.getAmount())
                                .onErrorResume(PaymentDeclined.class, ex -> discard(attempt).then(Mono.error(ex)))
                                .then(transactions.transactional(finish(attempt))))));
    }

    private Mono<Long> reconcile(CheckoutAttempt attempt) {
        return payments.paid(attempt.getPaymentKey(), attempt.getAmount()).flatMap(paid -> {
            if (paid) return transactions.transactional(finish(attempt));
            // 404 may race with the original HTTP request: retry the SAME key and amount.
            return payments.pay(attempt.getPaymentKey(), attempt.getAmount())
                    .onErrorResume(PaymentDeclined.class, ex -> discard(attempt).then(Mono.error(ex)))
                    .then(transactions.transactional(finish(attempt)));
        });
    }

    private Mono<Void> discard(CheckoutAttempt attempt) {
        return transactions.transactional(lock.acquire().then(attempts.findById(attempt.getId()))
                .flatMap(current -> attemptItems.findByAttemptIdOrderByIdAsc(current.getId()).collectList()
                        .flatMap(snapshot -> attemptItems.deleteAll(snapshot).then(attempts.delete(current)))));
    }

    private Mono<CheckoutAttempt> prepare() {
        return lock.acquire().then(attempts.findFirstByOrderByIdAsc()).flatMap(existing ->
                Mono.<CheckoutAttempt>error(new PaymentFailure("Предыдущая оплата ещё выясняется. Повторите запрос")))
                .switchIfEmpty(carts.findAllByOrderByIdAsc().collectList().flatMap(cart -> {
                    if (cart.isEmpty()) return Mono.empty();
                    return items.findAllById(cart.stream().map(CartItem::getItemId).toList()).collectMap(Item::getId)
                            .flatMap(byId -> Mono.fromCallable(() -> {
                                if (byId.size() != cart.size()) throw new IllegalStateException("Товар корзины не найден");
                                long amount = Money.total(cart.stream()
                                        .map(line -> Money.cost(byId.get(line.getItemId()).getPrice(), line.getQuantity())).toList());
                                return new Prepared(cart, byId, amount);
                            }).onErrorMap(ArithmeticException.class, AmountLimitException::new))
                            .flatMap(prepared -> attempts.save(new CheckoutAttempt(UUID.randomUUID().toString(), prepared.amount()))
                                    .flatMap(attempt -> attemptItems.saveAll(prepared.cart().stream()
                                            .map(line -> new CheckoutAttemptItem(attempt.getId(),
                                                    prepared.items().get(line.getItemId()), line.getQuantity())).toList())
                                            .then(Mono.just(attempt))));
                }));
    }

    private Mono<Long> finish(CheckoutAttempt attempt) {
        return lock.acquire().then(attempts.findById(attempt.getId()))
                .switchIfEmpty(Mono.error(new PaymentFailure("Оплата уже обработана. Проверьте список заказов")))
                .flatMap(current -> {
            if (!current.getPaymentKey().equals(attempt.getPaymentKey()))
                return Mono.error(new PaymentFailure("Исходная попытка оплаты изменилась"));
            return attemptItems.findByAttemptIdOrderByIdAsc(current.getId()).collectList().flatMap(snapshot ->
                    orders.save(new Order(LocalDateTime.now())).flatMap(order ->
                            Flux.fromIterable(snapshot).concatMap(line -> orderItems.save(new OrderItem(order.getId(),
                                    line.getItemId(), line.getTitle(), line.getImgPath(), line.getPrice(), line.getQuantity())))
                                    .thenMany(Flux.fromIterable(snapshot).concatMap(line -> carts.findByItemId(line.getItemId())
                                            .flatMap(inCart -> {
                                                int remaining = inCart.getQuantity() - line.getQuantity();
                                                if (remaining <= 0) return carts.delete(inCart);
                                                inCart.setQuantity(remaining);
                                                return carts.save(inCart).then();
                                            })))
                                    .then(attemptItems.deleteAll(snapshot))
                                    .then(attempts.delete(current))
                                    .thenReturn(order.getId())));
        });
    }

    private record Prepared(List<CartItem> cart, java.util.Map<Long, Item> items, long amount) { }
}
