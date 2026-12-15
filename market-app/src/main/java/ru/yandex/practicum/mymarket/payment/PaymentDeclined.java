package ru.yandex.practicum.mymarket.payment;

/** A definitive refusal: unlike a timeout, no payment was made. */
public class PaymentDeclined extends PaymentFailure {
    public PaymentDeclined(String message, Throwable cause) { super(message, cause); }
}
