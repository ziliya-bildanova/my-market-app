package ru.yandex.practicum.payment;

import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.payment.generated.model.BalanceResponse;
import ru.yandex.practicum.payment.generated.model.PaymentRequest;
import ru.yandex.practicum.payment.generated.model.PaymentResponse;

/** In-memory account for a demo service; synchronization makes debits and retries atomic. */
@Service
public class PaymentLedger {
    private long balance;
    private final Map<String, PaymentResponse> payments = new HashMap<>();

    public PaymentLedger(@Value("${payments.initial-balance:100000}") long initialBalance) {
        if (initialBalance < 0) throw new IllegalArgumentException("Начальный баланс не может быть отрицательным");
        this.balance = initialBalance;
    }

    public Mono<BalanceResponse> balance() {
        return Mono.fromSupplier(() -> {
            synchronized (this) { return new BalanceResponse(balance); }
        });
    }

    public Mono<PaymentResponse> pay(PaymentRequest request) {
        return Mono.fromSupplier(() -> debit(request));
    }

    public Mono<PaymentResponse> payment(String key) {
        return Mono.fromSupplier(() -> {
            synchronized (this) {
                PaymentResponse result = payments.get(key);
                if (result == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Платёж не найден");
                return result;
            }
        });
    }

    private synchronized PaymentResponse debit(PaymentRequest request) {
        if (request == null || request.getKey() == null || request.getKey().isBlank()
                || request.getKey().length() > 100 || request.getAmount() == null || request.getAmount() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неверные данные платежа");
        }
        PaymentResponse previous = payments.get(request.getKey());
        if (previous != null) {
            if (!previous.getAmount().equals(request.getAmount())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ключ платежа использован с другой суммой");
            }
            return previous;
        }
        if (balance < request.getAmount()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Недостаточно средств");
        }
        balance -= request.getAmount();
        PaymentResponse result = new PaymentResponse(request.getKey(), request.getAmount(), balance);
        payments.put(request.getKey(), result);
        return result;
    }
}
