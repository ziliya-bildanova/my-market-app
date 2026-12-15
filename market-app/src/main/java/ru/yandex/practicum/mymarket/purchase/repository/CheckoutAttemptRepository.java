package ru.yandex.practicum.mymarket.purchase.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.purchase.model.CheckoutAttempt;

public interface CheckoutAttemptRepository extends ReactiveCrudRepository<CheckoutAttempt, Integer> {
    Mono<CheckoutAttempt> findFirstByOrderByIdAsc();
}
