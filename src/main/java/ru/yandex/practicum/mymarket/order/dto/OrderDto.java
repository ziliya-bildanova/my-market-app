package ru.yandex.practicum.mymarket.order.dto;

import java.util.List;
import ru.yandex.practicum.mymarket.common.Money;
import ru.yandex.practicum.mymarket.order.model.OrderItem;

public record OrderDto(long id, List<OrderLineDto> items, long totalSum) {
    public static OrderDto of(long id, List<OrderItem> lines) {
        List<OrderLineDto> items = lines.stream().map(line -> new OrderLineDto(line.getTitle(), line.getImgPath(),
                line.getPrice(), line.getQuantity(), Money.cost(line.getPrice(), line.getQuantity()))).toList();
        return new OrderDto(id, items, Money.total(items.stream().map(OrderLineDto::cost).toList()));
    }
}
