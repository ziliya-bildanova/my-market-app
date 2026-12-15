package ru.yandex.practicum.mymarket.purchase.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

@Table("checkout_attempts")
public class CheckoutAttempt {
    @Id @Column("id") private Integer id;
    @Column("payment_key") private String paymentKey;
    @Column("amount") private long amount;

    public CheckoutAttempt() { }
    public CheckoutAttempt(String paymentKey, long amount) {
        this.paymentKey = paymentKey;
        this.amount = amount;
    }
    public Integer getId() { return id; }
    public String getPaymentKey() { return paymentKey; }
    public long getAmount() { return amount; }
}
