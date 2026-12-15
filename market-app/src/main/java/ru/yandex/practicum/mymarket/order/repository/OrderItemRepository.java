package ru.yandex.practicum.mymarket.order.repository;

import java.util.Collection;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import ru.yandex.practicum.mymarket.order.model.OrderItem;

public interface OrderItemRepository extends ReactiveCrudRepository<OrderItem, Long> {
    Flux<OrderItem> findByOrderIdOrderByIdAsc(Long orderId);
    Flux<OrderItem> findByOrderIdInOrderByIdAsc(Collection<Long> orderIds);
}
