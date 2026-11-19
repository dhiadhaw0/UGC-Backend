package com.yougc.service;

import com.yougc.entity.Dispute;
import com.yougc.enums.DisputeDecision;
import com.yougc.enums.DisputeStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DisputeStateMachineTest {

    private final DisputeStateMachine machine = new DisputeStateMachine();

    private static final Set<DisputeStatus> DECISIONS =
            EnumSet.of(DisputeStatus.RESOLVED_BRAND, DisputeStatus.RESOLVED_CREATOR, DisputeStatus.SPLIT);

    private static final Map<DisputeStatus, Set<DisputeStatus>> ALLOWED = Map.of(
            DisputeStatus.OPEN, EnumSet.of(DisputeStatus.UNDER_REVIEW, DisputeStatus.RESOLVED_BRAND, DisputeStatus.RESOLVED_CREATOR, DisputeStatus.SPLIT),
            DisputeStatus.UNDER_REVIEW, DECISIONS,
            DisputeStatus.RESOLVED_BRAND, EnumSet.noneOf(DisputeStatus.class),
            DisputeStatus.RESOLVED_CREATOR, EnumSet.noneOf(DisputeStatus.class),
            DisputeStatus.SPLIT, EnumSet.noneOf(DisputeStatus.class));

    private Dispute disputeIn(DisputeStatus status) {
        Dispute d = new Dispute(UUID.randomUUID(), UUID.randomUUID(), "raison");
        d.applyStatus(status);
        return d;
    }

    @ParameterizedTest
    @EnumSource(DisputeStatus.class)
    void everyAllowedTransitionWorksAndEveryOtherIsRejected(DisputeStatus from) {
        for (DisputeStatus to : DisputeStatus.values()) {
            Dispute dispute = disputeIn(from);
            if (ALLOWED.get(from).contains(to)) {
                assertThat(machine.transition(dispute, to)).isEqualTo(from);
                assertThat(dispute.getStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> machine.transition(dispute, to)).isInstanceOf(IllegalStateTransitionException.class);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(DisputeDecision.class)
    void everyDecisionMapsToADecisionStatus(DisputeDecision decision) {
        assertThat(DECISIONS).contains(DisputeStateMachine.statusOf(decision));
    }
}
