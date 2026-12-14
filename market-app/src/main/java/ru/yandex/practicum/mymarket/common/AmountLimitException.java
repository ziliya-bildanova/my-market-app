package ru.yandex.practicum.mymarket.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(value = HttpStatus.CONFLICT, reason = "Сумма корзины превышает допустимый предел")
public class AmountLimitException extends RuntimeException {
    public AmountLimitException(Throwable cause) {
        super("Сумма корзины превышает допустимый предел", cause);
    }
}
