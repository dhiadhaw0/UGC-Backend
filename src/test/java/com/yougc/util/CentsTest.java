package com.yougc.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CentsTest {

    @Test
    void convertsEurosToCentsExactly() {
        assertThat(Cents.of(new BigDecimal("12.34"))).isEqualTo(1234);
        assertThat(Cents.of(new BigDecimal("800"))).isEqualTo(80000);
        assertThat(Cents.of(new BigDecimal("0.01"))).isEqualTo(1);
        assertThat(Cents.of(new BigDecimal("371.87"))).isEqualTo(37187);
        assertThat(Cents.of(new BigDecimal("1000000.00"))).isEqualTo(100_000_000L);
    }

    @Test
    void neverRoundsSilently() {
        assertThatThrownBy(() -> Cents.of(new BigDecimal("10.005"))).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void roundTripsWithoutLossOfPrecision() {
        for (String amount : new String[]{"0.00", "0.07", "19.99", "65.63", "12345678.90"}) {
            assertThat(Cents.toAmount(Cents.of(new BigDecimal(amount)))).isEqualByComparingTo(amount);
        }
    }
}
