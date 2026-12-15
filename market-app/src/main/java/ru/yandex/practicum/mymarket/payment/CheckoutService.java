package ru.yandex.practicum.mymarket.payment;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class CheckoutService {
    private final PaymentGateway gateway;
    private final ru.yandex.practicum.mymarket.purchase.repository.CheckoutAttemptRepository attempts;
    public CheckoutService(PaymentGateway gateway,
            ru.yandex.practicum.mymarket.purchase.repository.CheckoutAttemptRepository attempts) {
        this.gateway = gateway; this.attempts = attempts;
    }

    public Mono<CheckoutAvailability> availability(long amount) {
        return attempts.findFirstByOrderByIdAsc().map(attempt -> new CheckoutAvailability(false, true,
                "Результат предыдущей оплаты неизвестен. Сначала уточните его; новая покупка пока запрещена"))
                .switchIfEmpty(gateway.balance().map(balance -> balance >= amount
                        ? new CheckoutAvailability(true, false, "")
                        : new CheckoutAvailability(false, false, "Недостаточно средств для покупки"))
                        .onErrorReturn(new CheckoutAvailability(false, false, "Сервис платежей недоступен")));
    }
}
