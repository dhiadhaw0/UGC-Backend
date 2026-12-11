package com.yougc.util;

import com.yougc.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrenciesTest {

    @Test
    void theDinarHasThreeDecimalsAndTheEuroTwo() {
        assertThat(Currencies.decimals("TND")).isEqualTo(3);
        assertThat(Currencies.decimals("tnd")).isEqualTo(3);
        assertThat(Currencies.decimals("EUR")).isEqualTo(2);
        assertThat(Currencies.minorUnit("TND")).isEqualByComparingTo("0.001");
        assertThat(Currencies.minorUnit("EUR")).isEqualByComparingTo("0.01");
    }

    @Test
    void anUnknownCurrencyIsNeverMorePermissiveThanTheEuro() {
        assertThat(Currencies.decimals("XYZ")).isEqualTo(2);
        assertThat(Currencies.decimals(null)).isEqualTo(2);
    }

    @Test
    void onlyTheDinarAndTheEuroAreSupported() {
        assertThat(Currencies.isSupported("TND")).isTrue();
        assertThat(Currencies.isSupported(" eur ")).isTrue();
        assertThat(Currencies.isSupported("USD")).isFalse();
        assertThat(Currencies.isSupported(null)).isFalse();
    }

    @Test
    void anAbsentCurrencyMeansThePlatformCurrencyAndAnUnknownOneIsRefused() {
        assertThat(Currencies.requestedOrPlatform(null)).isEqualTo(Currencies.PLATFORM);
        assertThat(Currencies.requestedOrPlatform("  ")).isEqualTo(Currencies.PLATFORM);
        assertThat(Currencies.requestedOrPlatform("tnd")).isEqualTo("TND");
        assertThatThrownBy(() -> Currencies.requestedOrPlatform("USD"))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getCode()).isEqualTo("CURRENCY_NOT_SUPPORTED"));
    }

    @Test
    void anAmountMoreAccurateThanItsCurrencyIsRefusedNotRounded() {
        assertThat(Currencies.checkedAmount(new BigDecimal("12.345"), "TND")).isEqualByComparingTo("12.345");
        assertThat(Currencies.checkedAmount(new BigDecimal("12.34"), "TND")).isEqualTo(new BigDecimal("12.340"));
        assertThat(Currencies.checkedAmount(new BigDecimal("12.340"), "EUR")).isEqualTo(new BigDecimal("12.34"));
        assertThat(Currencies.checkedAmount(null, "EUR")).isNull();
        assertThatThrownBy(() -> Currencies.checkedAmount(new BigDecimal("12.345"), "EUR"))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getCode()).isEqualTo("AMOUNT_PRECISION_INVALID"));
        assertThatThrownBy(() -> Currencies.checkedAmount(new BigDecimal("0.0001"), "TND"))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void aComputedAmountIsRoundedToTheSmallestUnitOfItsCurrency() {
        BigDecimal commission = new BigDecimal("123.456").multiply(new BigDecimal("15")).divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP);
        assertThat(Currencies.round(commission, "TND", RoundingMode.HALF_UP)).isEqualByComparingTo("18.518");
        assertThat(Currencies.round(commission, "EUR", RoundingMode.HALF_UP)).isEqualByComparingTo("18.52");
    }
}
