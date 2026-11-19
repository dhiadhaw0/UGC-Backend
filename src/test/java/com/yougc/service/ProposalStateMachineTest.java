package com.yougc.service;

import com.yougc.entity.CampaignProposal;
import com.yougc.entity.SuggestedTeam;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.ProposalSource;
import com.yougc.enums.ProposalStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProposalStateMachineTest {

    private final ProposalStateMachine machine = new ProposalStateMachine();

    private SuggestedTeam team(ProposalStatus status) {
        SuggestedTeam t = new SuggestedTeam(UUID.randomUUID(), "t", null, BigDecimal.TEN, BudgetTier.STANDARD, null,
                BigDecimal.ONE, ProposalSource.RULES);
        t.applyStatus(status);
        return t;
    }

    private CampaignProposal proposal(ProposalStatus status) {
        CampaignProposal p = new CampaignProposal(UUID.randomUUID(), UUID.randomUUID(), "p", BudgetTier.STANDARD,
                BigDecimal.TEN, "d");
        p.applyStatus(status);
        return p;
    }

    @ParameterizedTest
    @CsvSource({"PENDING,ACCEPTED", "PENDING,REJECTED"})
    void allowedTransitions(ProposalStatus from, ProposalStatus to) {
        SuggestedTeam t = team(from);
        CampaignProposal p = proposal(from);

        assertThat(machine.transition(t, to)).isEqualTo(from);
        assertThat(machine.transition(p, to)).isEqualTo(from);
        assertThat(t.getStatus()).isEqualTo(to);
        assertThat(p.getStatus()).isEqualTo(to);
    }

    @ParameterizedTest
    @CsvSource({"PENDING,PENDING", "ACCEPTED,PENDING", "ACCEPTED,REJECTED", "ACCEPTED,ACCEPTED", "REJECTED,PENDING",
            "REJECTED,ACCEPTED", "REJECTED,REJECTED"})
    void forbiddenTransitions(ProposalStatus from, ProposalStatus to) {
        SuggestedTeam t = team(from);
        CampaignProposal p = proposal(from);

        assertThatThrownBy(() -> machine.transition(t, to)).isInstanceOf(IllegalStateTransitionException.class);
        assertThatThrownBy(() -> machine.transition(p, to)).isInstanceOf(IllegalStateTransitionException.class);
        assertThat(t.getStatus()).isEqualTo(from);
        assertThat(p.getStatus()).isEqualTo(from);
    }

    @Test
    void proximityRanksSameCityThenContainingCityThenOthers() {
        assertThat(MatchingService.proximity("Paris", "paris ")).isEqualTo(2);
        assertThat(MatchingService.proximity("Paris", "Paris 11e")).isEqualTo(1);
        assertThat(MatchingService.proximity("Paris 11e", "Paris")).isEqualTo(1);
        assertThat(MatchingService.proximity("Paris", "Lyon")).isZero();
        assertThat(MatchingService.proximity(null, "Lyon")).isZero();
        assertThat(MatchingService.proximity("Paris", " ")).isZero();
    }
}
