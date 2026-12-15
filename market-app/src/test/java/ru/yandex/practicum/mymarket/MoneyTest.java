package ru.yandex.practicum.mymarket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import ru.yandex.practicum.mymarket.common.Money;

class MoneyTest {
    @Test
    void calculatesAmountsWithoutOverflow() {
        assertThat(Money.cost(1_500, 2)).isEqualTo(3_000);
        assertThat(Money.total(List.of(3_000L, 4_000L))).isEqualTo(7_000);
        assertThatThrownBy(() -> Money.cost(Long.MAX_VALUE, 2)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> Money.total(List.of(Long.MAX_VALUE, 1L))).isInstanceOf(ArithmeticException.class);
    }
}
