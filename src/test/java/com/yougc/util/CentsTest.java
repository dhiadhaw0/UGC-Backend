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

    @Test
    void theDinarIsConvertedToMillimesAndTheEuroToCents() {
        assertThat(Cents.of(new BigDecimal("12.345"), "TND")).isEqualTo(12_345);
        assertThat(Cents.of(new BigDecimal("12.34"), "TND")).isEqualTo(12_340);
        assertThat(Cents.of(new BigDecimal("12.34"), "EUR")).isEqualTo(1_234);
        assertThat(Cents.of(new BigDecimal("0.001"), "TND")).isEqualTo(1);
        assertThat(Cents.of(new BigDecimal("12.340"), "EUR")).as("zéro final : pas une décimale de plus").isEqualTo(1_234);
    }

    @Test
    void aThirdDecimalOnAnEuroAmountIsAnErrorNotARounding() {
        assertThatThrownBy(() -> Cents.of(new BigDecimal("12.345"), "EUR")).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> Cents.of(new BigDecimal("12.3456"), "TND")).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void minorUnitsRoundTripPerCurrency() {
        for (String amount : new String[]{"0.001", "0.999", "19.995", "12345678.900"}) {
            assertThat(Cents.toAmount(Cents.of(new BigDecimal(amount), "TND"), "TND")).isEqualByComparingTo(amount);
        }
        assertThat(Cents.toAmount(1_234L, "EUR")).isEqualByComparingTo("12.34");
    }
}
