package ru.yandex.practicum.mymarket.payment;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class CheckoutService {
    private final PaymentGateway gateway;
    public CheckoutService(PaymentGateway gateway) { this.gateway = gateway; }

    public Mono<CheckoutAvailability> availability(long amount) {
        return gateway.balance().map(balance -> balance >= amount
                ? new CheckoutAvailability(true, "")
                : new CheckoutAvailability(false, "Недостаточно средств для покупки"))
                .onErrorReturn(new CheckoutAvailability(false, "Сервис платежей недоступен"));
    }
}
