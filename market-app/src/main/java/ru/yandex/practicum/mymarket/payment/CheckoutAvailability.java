package ru.yandex.practicum.mymarket.payment;

public record CheckoutAvailability(boolean allowed, boolean pending, String message) { }
