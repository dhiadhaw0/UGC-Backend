package com.yougc.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlanCalculatorTest {

    private static final BigDecimal PRICE = new BigDecimal("150.00");
    private static final long VIEWS = 20_000;

    @Test
    void creatorCountGivesBudgetAndReach() {
        PlanCalculator.Plan plan = PlanCalculator.compute(null, null, 40, PRICE, VIEWS);
        assertThat(plan.expectedCreators()).isEqualTo(40);
        assertThat(plan.budgetTotal()).isEqualByComparingTo("6000.00");
        assertThat(plan.estimatedReach()).isEqualTo(800_000);
    }

    @Test
    void budgetGivesTheCreatorCountRoundedDown() {
        PlanCalculator.Plan plan = PlanCalculator.compute(null, new BigDecimal("1000.00"), null, PRICE, VIEWS);
        assertThat(plan.expectedCreators()).isEqualTo(6); // 1000 / 150 = 6,67
        assertThat(plan.budgetTotal()).isEqualByComparingTo("1000.00"); // le budget de la marque n'est pas écrasé
        assertThat(plan.estimatedReach()).isEqualTo(120_000);
    }

    @Test
    void targetReachGivesTheCreatorCountRoundedUp() {
        PlanCalculator.Plan plan = PlanCalculator.compute(250_000L, null, null, PRICE, VIEWS);
        assertThat(plan.expectedCreators()).isEqualTo(13); // 250000 / 20000 = 12,5
        assertThat(plan.budgetTotal()).isEqualByComparingTo("1950.00");
        assertThat(plan.estimatedReach()).isEqualTo(250_000);
    }

    @Test
    void valuesProvidedByTheBrandAreNeverOverwritten() {
        PlanCalculator.Plan plan = PlanCalculator.compute(1_000_000L, new BigDecimal("9999.99"), 10, PRICE, VIEWS);
        assertThat(plan.expectedCreators()).isEqualTo(10);
        assertThat(plan.budgetTotal()).isEqualByComparingTo("9999.99");
        assertThat(plan.estimatedReach()).isEqualTo(1_000_000);
    }

    @Test
    void creatorCountWinsOverBudgetWhenBothAreGiven() {
        PlanCalculator.Plan plan = PlanCalculator.compute(null, new BigDecimal("1000.00"), 4, PRICE, VIEWS);
        assertThat(plan.expectedCreators()).isEqualTo(4);
    }

    @Test
    void absurdBudgetsAreClampedInsteadOfOverflowing() {
        PlanCalculator.Plan plan = PlanCalculator.compute(null, new BigDecimal("9999999999.99"), null, new BigDecimal("0.01"), VIEWS);
        assertThat(plan.expectedCreators()).isEqualTo(1_000_000); // l'appelant le refusera (au plus 120)
    }

    @Test
    void atLeastOneQuantityAndPositiveAveragesAreRequired() {
        assertThatThrownBy(() -> PlanCalculator.compute(null, null, null, PRICE, VIEWS)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlanCalculator.compute(null, null, 3, BigDecimal.ZERO, VIEWS)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlanCalculator.compute(null, null, 3, PRICE, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
