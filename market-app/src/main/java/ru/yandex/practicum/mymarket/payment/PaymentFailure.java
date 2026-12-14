package ru.yandex.practicum.mymarket.payment;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class PaymentFailure extends RuntimeException {
    public PaymentFailure(String message) { super(message); }
    public PaymentFailure(String message, Throwable cause) { super(message, cause); }
}
