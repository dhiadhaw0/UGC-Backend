package com.yougc.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AnalyticsMathTest {

    @Test
    void engagementIsInteractionsOverViews() {
        assertThat(AnalyticsService.engagement(700, 10_000)).isEqualByComparingTo("0.0700");
        assertThat(AnalyticsService.engagement(1, 3)).isEqualByComparingTo("0.3333");
        assertThat(AnalyticsService.engagement(0, 0)).isEqualByComparingTo("0");
        assertThat(AnalyticsService.engagement(5, 0)).isEqualByComparingTo("0"); // pas de division par zéro
    }

    @Test
    void cpmIsCostPerThousandViews() {
        assertThat(AnalyticsService.cpm(new BigDecimal("400.00"), 30_000)).isEqualByComparingTo("13.33");
        assertThat(AnalyticsService.cpm(new BigDecimal("100.00"), 1_000)).isEqualByComparingTo("100.00");
        assertThat(AnalyticsService.cpm(new BigDecimal("100.00"), 0)).isNull();
        assertThat(AnalyticsService.cpm(BigDecimal.ZERO, 5_000)).isEqualByComparingTo("0");
    }
}
