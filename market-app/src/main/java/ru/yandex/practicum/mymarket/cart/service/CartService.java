package ru.yandex.practicum.mymarket.cart.service;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.dto.CartAction;
import ru.yandex.practicum.mymarket.common.Money;
import ru.yandex.practicum.mymarket.common.AmountLimitException;
import ru.yandex.practicum.mymarket.cart.dto.CartDto;
import ru.yandex.practicum.mymarket.cart.model.CartItem;
import ru.yandex.practicum.mymarket.cart.repository.CartItemRepository;
import ru.yandex.practicum.mymarket.item.dto.ItemDto;
import ru.yandex.practicum.mymarket.item.cache.ItemCache;
import reactor.core.publisher.Flux;
import ru.yandex.practicum.mymarket.item.exception.ItemNotFoundException;
import ru.yandex.practicum.mymarket.item.repository.ItemRepository;

@Service
public class CartService {
    private final CartItemRepository carts;
    private final ItemRepository items;
    private final CartLock lock;
    private final ItemCache cache;
    public CartService(CartItemRepository carts, ItemRepository items, CartLock lock, ItemCache cache) {
        this.carts = carts; this.items = items; this.lock = lock; this.cache = cache;
    }

    public Mono<CartDto> getCart() {
        return carts.findAllByOrderByIdAsc().collectList().flatMap(lines ->
            Flux.fromIterable(lines).flatMap(line -> cache.item(line.getItemId(), () -> items.findById(line.getItemId())))
                    .collectMap(item -> item.getId())
                .map(byId -> {
                    List<ItemDto> result = lines.stream().map(line -> ItemDto.of(byId.get(line.getItemId()), line.getQuantity())).toList();
                    return new CartDto(result, Money.total(result.stream().map(item -> Money.cost(item.price(), item.count())).toList()));
                }));
    }

    public Mono<Map<Long, Integer>> getItemCounts(List<Long> ids) {
        if (ids.isEmpty()) return Mono.just(Map.of());
        return carts.findByItemIdIn(ids)
                .collectMap(CartItem::getItemId, CartItem::getQuantity);
    }

    public Mono<Integer> getItemCount(long id) {
        return carts.findByItemId(id).map(CartItem::getQuantity).defaultIfEmpty(0);
    }

    @Transactional
    public Mono<Void> changeItemCount(long id, CartAction action) {
        return lock.acquire().then(items.findById(id).switchIfEmpty(Mono.error(new ItemNotFoundException(id))))
                .flatMap(item -> carts.findAllByOrderByIdAsc().collectList().flatMap(current -> {
                    CartItem existing = current.stream().filter(line -> line.getItemId() == id).findFirst().orElse(null);
                    int oldCount = existing == null ? 0 : existing.getQuantity();
                    int count;
                    try {
                        count = switch (action) {
                            case PLUS -> Math.addExact(oldCount, 1);
                            case MINUS -> Math.max(0, oldCount - 1);
                            case DELETE -> 0;
                        };
                    } catch (ArithmeticException ex) {
                        return Mono.error(new AmountLimitException(ex));
                    }
                    return items.findAllById(current.stream().map(CartItem::getItemId).toList())
                            .collectMap(product -> product.getId())
                            .flatMap(byId -> Mono.fromCallable(() -> {
                                long total = 0;
                                for (CartItem line : current) {
                                    int quantity = line.getItemId() == id ? count : line.getQuantity();
                                    total = Math.addExact(total, Money.cost(byId.get(line.getItemId()).getPrice(), quantity));
                                }
                                if (existing == null && count > 0) Math.addExact(total, Money.cost(item.getPrice(), count));
                                return count;
                            }).onErrorMap(ArithmeticException.class, AmountLimitException::new))
                            .flatMap(validCount -> {
                                if (existing == null) return validCount == 0 ? Mono.empty() : carts.save(new CartItem(id, validCount)).then();
                                if (validCount == 0) return carts.delete(existing);
                                existing.setQuantity(validCount);
                                return carts.save(existing).then();
                            });
                })).then();
    }
}
