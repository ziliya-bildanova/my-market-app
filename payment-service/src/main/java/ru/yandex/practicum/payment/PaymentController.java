package ru.yandex.practicum.payment;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.payment.generated.api.ApiApi;
import ru.yandex.practicum.payment.generated.model.BalanceResponse;
import ru.yandex.practicum.payment.generated.model.PaymentRequest;
import ru.yandex.practicum.payment.generated.model.PaymentResponse;

@RestController
public class PaymentController implements ApiApi {
    private final PaymentLedger ledger;

    public PaymentController(PaymentLedger ledger) { this.ledger = ledger; }

    @Override
    public Mono<ResponseEntity<BalanceResponse>> getBalance(ServerWebExchange exchange) {
        return ledger.balance().map(ResponseEntity::ok);
    }

    @Override
    public Mono<ResponseEntity<PaymentResponse>> createPayment(Mono<PaymentRequest> request, ServerWebExchange exchange) {
        return request.flatMap(ledger::pay).map(ResponseEntity::ok);
    }

    @Override
    public Mono<ResponseEntity<PaymentResponse>> getPayment(String key, ServerWebExchange exchange) {
        return ledger.payment(key).map(ResponseEntity::ok);
    }
}
