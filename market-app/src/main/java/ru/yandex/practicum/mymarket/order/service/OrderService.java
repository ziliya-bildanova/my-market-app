package ru.yandex.practicum.mymarket.order.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import ru.yandex.practicum.mymarket.order.model.OrderItem;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.order.dto.OrderDto;
import ru.yandex.practicum.mymarket.order.exception.OrderNotFoundException;
import ru.yandex.practicum.mymarket.order.repository.OrderItemRepository;
import ru.yandex.practicum.mymarket.order.repository.OrderRepository;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final OrderItemRepository lines;
    public OrderService(OrderRepository orders, OrderItemRepository lines) { this.orders = orders; this.lines = lines; }
    public Flux<OrderDto> getOrders() {
        return orders.findAllByOrderByIdDesc().collectList().flatMapMany(found -> {
            if (found.isEmpty()) return Flux.empty();
            return lines.findByOrderIdInOrderByIdAsc(found.stream().map(order -> order.getId()).toList())
                    .collectList().flatMapMany(all -> {
                        Map<Long, List<OrderItem>> grouped = all.stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
                        return Flux.fromIterable(found).map(order -> OrderDto.of(order.getId(),
                                grouped.getOrDefault(order.getId(), List.of())));
                    });
        });
    }
    public Mono<OrderDto> getOrder(long id) {
        return orders.findById(id).switchIfEmpty(Mono.error(new OrderNotFoundException(id)))
                .flatMap(order -> lines.findByOrderIdOrderByIdAsc(id).collectList().map(found -> OrderDto.of(id, found)));
    }
}
