package ru.yandex.practicum.mymarket.purchase.repository;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import ru.yandex.practicum.mymarket.purchase.model.CheckoutAttemptItem;

public interface CheckoutAttemptItemRepository extends ReactiveCrudRepository<CheckoutAttemptItem, Long> {
    Flux<CheckoutAttemptItem> findByAttemptIdOrderByIdAsc(int attemptId);
}
