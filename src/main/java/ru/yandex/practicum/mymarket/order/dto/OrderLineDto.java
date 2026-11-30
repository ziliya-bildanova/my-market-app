package ru.yandex.practicum.mymarket.order.dto;

public record OrderLineDto(String title, String imgPath, long price, int count, long cost) { }
