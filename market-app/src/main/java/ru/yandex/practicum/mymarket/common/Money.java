package ru.yandex.practicum.mymarket.common;

import java.util.Collection;

/** Денежные суммы в целых рублях; переполнение не должно искажать стоимость заказа. */
public final class Money {
    private Money() { }
    public static long cost(long price, int quantity) { return Math.multiplyExact(price, quantity); }
    public static long total(Collection<Long> costs) {
        long sum = 0;
        for (long cost : costs) sum = Math.addExact(sum, cost);
        return sum;
    }
}
