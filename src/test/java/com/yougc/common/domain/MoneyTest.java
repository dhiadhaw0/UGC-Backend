package com.yougc.common.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void amountIsAlwaysScaledToTwoDecimals() {
        assertThat(Money.eur("10").amount().toPlainString()).isEqualTo("10.00");
        assertThat(Money.eur("10.005").amount().toPlainString()).isEqualTo("10.01");
    }

    @Test
    void currencyIsNormalizedToUpperCase() {
        assertThat(new Money(BigDecimal.ONE, "eur").currency()).isEqualTo("EUR");
    }

    @Test
    void percentUsesHalfUpRounding() {
        // 15 % de 33,33 € = 4,9995 -> 5,00 €
        assertThat(Money.eur("33.33").percent(new BigDecimal("15"))).isEqualTo(Money.eur("5.00"));
        assertThat(Money.eur("1000").percent(new BigDecimal("15"))).isEqualTo(Money.eur("150.00"));
    }

    @Test
    void platformFeePlusCreatorShareEqualsTotal() {
        Money total = Money.eur("1234.57");
        Money fee = total.percent(new BigDecimal("15"));
        Money creator = total.minus(fee);

        assertThat(fee.plus(creator)).isEqualTo(total);
    }

    @Test
    void arithmeticRejectsMixedCurrencies() {
        assertThatThrownBy(() -> Money.eur("1").plus(new Money(BigDecimal.ONE, "USD")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidCurrencyIsRejected() {
        assertThatThrownBy(() -> new Money(BigDecimal.ONE, "EURO")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void signHelpers() {
        assertThat(Money.zero("EUR").isZero()).isTrue();
        assertThat(Money.eur("-0.01").isNegative()).isTrue();
        assertThat(Money.eur("2").isGreaterThan(Money.eur("1"))).isTrue();
    }
}
