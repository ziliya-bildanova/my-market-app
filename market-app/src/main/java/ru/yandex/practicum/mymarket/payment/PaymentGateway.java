package ru.yandex.practicum.mymarket.payment;

import reactor.core.publisher.Mono;

public interface PaymentGateway {
    Mono<Long> balance();
    Mono<Void> pay(String key, long amount);
    /** true — списан, false — достоверно отсутствует; ошибка — результат неизвестен. */
    Mono<Boolean> paid(String key, long amount);
}
