package com.yougc.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Calcul de la retenue à la source : base NET ou GROSS, arrondi par devise, jamais plus que ce que le créateur reçoit. */
class WithholdingMathTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void netBaseTakesThePercentageOfWhatRemainsAfterTheCommission() {
        // 500 − 75 = 425 ; 10 % = 42.50
        assertThat(WithholdingService.compute(d("500.00"), d("75.00"), d("10"), false, "EUR")).isEqualByComparingTo("42.50");
    }

    @Test
    void grossBaseTakesThePercentageOfTheWholeShare() {
        assertThat(WithholdingService.compute(d("500.00"), d("75.00"), d("10"), true, "EUR")).isEqualByComparingTo("50.00");
    }

    @Test
    void theAmountIsRoundedToTheCurrencyPrecision() {
        // 333.33 × 15 % = 49.9995 → 50.00 (EUR, 2 décimales) ; TND : 3 décimales
        assertThat(WithholdingService.compute(d("333.33"), BigDecimal.ZERO, d("15"), false, "EUR")).isEqualByComparingTo("50.00");
        assertThat(WithholdingService.compute(d("333.333"), BigDecimal.ZERO, d("15"), false, "TND")).isEqualByComparingTo("50.000");
        assertThat(WithholdingService.compute(d("333.333"), BigDecimal.ZERO, d("15"), false, "TND").scale()).isEqualTo(3);
    }

    @Test
    void neverMoreThanWhatTheCreatorWouldReceive() {
        // base brute 100 % sur une part dont la commission est déjà de 15 : on ne dépasse pas 85
        assertThat(WithholdingService.compute(d("100.00"), d("15.00"), d("100"), true, "EUR")).isEqualByComparingTo("85.00");
    }

    @Test
    void aZeroRateRetainsNothing() {
        assertThat(WithholdingService.compute(d("500.00"), d("75.00"), BigDecimal.ZERO, false, "EUR")).isEqualByComparingTo("0");
    }
}
