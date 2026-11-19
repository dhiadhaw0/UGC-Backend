package com.yougc.service;

import com.yougc.entity.DefaultRole;
import com.yougc.entity.RateRange;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.exception.BusinessRuleException;
import com.yougc.repository.RateRangeRepository;
import com.yougc.service.BudgetService.TeamLine;
import com.yougc.util.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class BudgetServiceTest {

    private RateRangeRepository repo;
    private BudgetService service;

    @BeforeEach
    void setUp() {
        repo = Mockito.mock(RateRangeRepository.class);
        service = new BudgetService(repo);
        when(repo.findByRoleAndBudgetTier(any(), any())).thenReturn(Optional.empty());
        range(CreativeRole.PHOTOGRAPHER, BudgetTier.STANDARD, 350, 700);
        range(CreativeRole.MODEL, BudgetTier.STANDARD, 200, 500);
        range(CreativeRole.MUA, BudgetTier.STANDARD, 150, 300);
    }

    private void range(CreativeRole role, BudgetTier tier, int min, int max) {
        when(repo.findByRoleAndBudgetTier(role, tier))
                .thenReturn(Optional.of(new RateRange(role, tier, BigDecimal.valueOf(min), BigDecimal.valueOf(max))));
    }

    @Test
    void teamCostIsTheSumOfRateTimesQuantity() {
        Money total = service.estimateTeamCost(List.of(
                new TeamLine(CreativeRole.PHOTOGRAPHER, 1, new BigDecimal("450.50")),
                new TeamLine(CreativeRole.MODEL, 2, new BigDecimal("300")),
                new TeamLine(CreativeRole.MUA, 1, new BigDecimal("0.01"))));

        assertThat(total).isEqualTo(Money.eur("1050.51"));
    }

    @Test
    void emptyTeamCostsZero() {
        assertThat(service.estimateTeamCost(List.of())).isEqualTo(Money.zero("EUR"));
    }

    @Test
    void teamLinesRejectInvalidQuantitiesAndRates() {
        assertThatThrownBy(() -> new TeamLine(CreativeRole.MODEL, 0, BigDecimal.ONE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamLine(CreativeRole.MODEL, 1, new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeamLine(CreativeRole.MODEL, 1, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rateWithinRangeIsInclusiveOnBothBounds() {
        assertThat(service.isRateWithinRange(CreativeRole.PHOTOGRAPHER, BudgetTier.STANDARD, new BigDecimal("350"))).isTrue();
        assertThat(service.isRateWithinRange(CreativeRole.PHOTOGRAPHER, BudgetTier.STANDARD, new BigDecimal("700"))).isTrue();
        assertThat(service.isRateWithinRange(CreativeRole.PHOTOGRAPHER, BudgetTier.STANDARD, new BigDecimal("349.99"))).isFalse();
        assertThat(service.isRateWithinRange(CreativeRole.PHOTOGRAPHER, BudgetTier.STANDARD, new BigDecimal("700.01"))).isFalse();
    }

    @Test
    void unknownRangeMeansNotWithinRange() {
        assertThat(service.isRateWithinRange(CreativeRole.STUDIO, BudgetTier.PREMIUM, BigDecimal.TEN)).isFalse();
    }

    @Test
    void assertRateThrowsABusinessRuleWithTheAllowedBounds() {
        service.assertRateWithinRange(CreativeRole.MODEL, BudgetTier.STANDARD, new BigDecimal("250"));

        assertThatThrownBy(() -> service.assertRateWithinRange(CreativeRole.MODEL, BudgetTier.STANDARD, new BigDecimal("50")))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("RATE_OUT_OF_RANGE");
                    assertThat(e.getMessage()).contains("200").contains("500");
                });
        assertThatThrownBy(() -> service.assertRateWithinRange(CreativeRole.STUDIO, BudgetTier.PREMIUM, BigDecimal.TEN))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getCode()).isEqualTo("RATE_RANGE_UNDEFINED"));
    }

    @Test
    void minimumBudgetOnlyCountsRequiredRolesTimesQuantity() {
        List<DefaultRole> roles = List.of(
                new DefaultRole(CreativeRole.PHOTOGRAPHER, true, 1),
                new DefaultRole(CreativeRole.MODEL, true, 2),
                new DefaultRole(CreativeRole.MUA, false, 1)); // optionnel : ignoré

        assertThat(service.minimumBudget(roles, BudgetTier.STANDARD)).isEqualTo(Money.eur("750.00")); // 350 + 2×200
        assertThat(service.maximumBudget(roles, BudgetTier.STANDARD)).isEqualTo(Money.eur("1700.00")); // 700 + 2×500
    }

    @Test
    void minimumBudgetIsZeroWhenNoRoleIsRequired() {
        assertThat(service.minimumBudget(List.of(new DefaultRole(CreativeRole.MUA, false, 1)), BudgetTier.STANDARD))
                .isEqualTo(Money.zero("EUR"));
    }
}
