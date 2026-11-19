package com.yougc.util;

import com.yougc.util.BrandFitFormula.Components;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BrandFitFormulaTest {

    @Test
    void weightsFromTheSpecSumToOne() {
        double sum = BrandFitFormula.W_CATEGORY + BrandFitFormula.W_STYLE + BrandFitFormula.W_AUDIENCE
                + BrandFitFormula.W_PERFORMANCE + BrandFitFormula.W_RELIABILITY + BrandFitFormula.W_HISTORY;

        assertThat(sum).isEqualTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(BrandFitFormula.W_CATEGORY).isEqualTo(0.35);
        assertThat(BrandFitFormula.W_STYLE).isEqualTo(0.25);
    }

    @Test
    void perfectComponentsGiveOneAndZeroComponentsGiveZero() {
        assertThat(BrandFitFormula.compute(new Components(1, 1, 1, 1, 1, 1)).score()).isEqualTo(1.0);
        assertThat(BrandFitFormula.compute(new Components(0, 0, 0, 0, 0, 0)).score()).isEqualTo(0.0);
    }

    @Test
    void knownWeightedSum() {
        // 0.35·1 + 0.25·0.5 + 0.15·0.5 + 0.15·0.8 + 0.05·1 + 0.05·0.2 = 0.35+0.125+0.075+0.12+0.05+0.01 = 0.73
        double score = BrandFitFormula.compute(new Components(1, 0.5, 0.5, 0.8, 1, 0.2)).score();

        assertThat(score).isEqualTo(0.73, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void categoryHasTheBiggestWeight() {
        double onlyCategory = BrandFitFormula.compute(new Components(1, 0, 0, 0, 0, 0)).score();
        double onlyStyle = BrandFitFormula.compute(new Components(0, 1, 0, 0, 0, 0)).score();

        assertThat(onlyCategory).isGreaterThan(onlyStyle);
    }

    @Test
    void scoreIsAlwaysWithinZeroAndOne() {
        Random random = new Random(42);
        for (int i = 0; i < 1000; i++) {
            double score = BrandFitFormula.compute(new Components(random.nextDouble(), random.nextDouble(),
                    random.nextDouble(), random.nextDouble(), random.nextDouble(), random.nextDouble())).score();
            assertThat(score).isBetween(0.0, 1.0);
        }
    }

    @ParameterizedTest
    @CsvSource({"-0.1", "1.01", "NaN"})
    void componentsOutsideTheUnitIntervalAreRejected(double bad) {
        assertThatThrownBy(() -> new Components(bad, 0, 0, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Components(0, 0, 0, 0, 0, bad)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"0,0,1.0", "1,0,0.9", "0,1,0.95", "2,3,0.65", "10,0,0.0", "0,30,0.0", "5,10,0.0"})
    void reliabilityIs100MinusTenPerLateMinusFivePerDecline(int late, int declines, double expected) {
        assertThat(BrandFitFormula.reliability(late, declines)).isEqualTo(expected, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void reliabilityRejectsNegativeCounts() {
        assertThatThrownBy(() -> BrandFitFormula.reliability(-1, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
