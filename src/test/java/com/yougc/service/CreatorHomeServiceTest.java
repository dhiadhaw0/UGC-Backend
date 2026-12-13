package com.yougc.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Estimation du délai de validation : médiane en jours entiers, jamais inventée sous le minimum d'échantillons. */
class CreatorHomeServiceTest {

    private static long days(double d) {
        return (long) (d * Duration.ofDays(1).toSeconds());
    }

    @Test
    void belowTheMinimumNothingIsEstimated() {
        assertThat(CreatorHomeService.medianDays(List.of())).isNull();
        assertThat(CreatorHomeService.medianDays(List.of(days(1), days(2), days(3), days(4)))).isNull();
    }

    @Test
    void theMedianIsRoundedUpToWholeDays() {
        assertThat(CreatorHomeService.medianDays(List.of(days(1), days(2), days(3), days(4), days(10)))).isEqualTo(3);
        assertThat(CreatorHomeService.medianDays(List.of(days(1), days(2), days(2.2), days(4), days(10)))).isEqualTo(3);
    }

    @Test
    void anEvenNumberTakesTheMiddleOfTheTwoValues() {
        assertThat(CreatorHomeService.medianDays(List.of(days(1), days(1), days(2), days(4), days(6), days(9)))).isEqualTo(3);
    }

    @Test
    void anInstantValidationStillShowsAtLeastOneDay() {
        assertThat(CreatorHomeService.medianDays(List.of(0L, 0L, 0L, 0L, 0L))).isEqualTo(1);
        assertThat(CreatorHomeService.medianDays(List.of(-5L, -5L, -5L, -5L, -5L))).isEqualTo(1);
    }
}
