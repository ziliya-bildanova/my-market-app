package ru.yandex.practicum.mymarket.payment;

import reactor.core.publisher.Mono;

public interface PaymentGateway {
    Mono<Long> balance();
    Mono<Void> pay(String key, long amount);
}
