package com.yougc.service;

import com.yougc.entity.Creator;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreatorVerificationStateMachineTest {

    private final CreatorVerificationStateMachine machine = new CreatorVerificationStateMachine();

    private Creator creatorIn(VerificationStatus status) {
        Creator c = new Creator(UUID.randomUUID(), "Name", "name_1", CreativeRole.MODEL);
        if (status != VerificationStatus.PENDING) {
            c.applyVerificationStatus(status);
        }
        return c;
    }

    @ParameterizedTest
    @CsvSource({"PENDING,VERIFIED", "PENDING,REJECTED", "VERIFIED,REJECTED", "REJECTED,VERIFIED"})
    void allowedTransitions(VerificationStatus from, VerificationStatus to) {
        Creator creator = creatorIn(from);

        VerificationStatus previous = machine.transition(creator, to);

        assertThat(previous).isEqualTo(from);
        assertThat(creator.getVerificationStatus()).isEqualTo(to);
    }

    @ParameterizedTest
    @CsvSource({"PENDING,PENDING", "VERIFIED,VERIFIED", "VERIFIED,PENDING", "REJECTED,REJECTED", "REJECTED,PENDING"})
    void forbiddenTransitionsThrowAndLeaveTheStatusUnchanged(VerificationStatus from, VerificationStatus to) {
        Creator creator = creatorIn(from);

        assertThatThrownBy(() -> machine.transition(creator, to)).isInstanceOf(IllegalStateTransitionException.class);
        assertThat(creator.getVerificationStatus()).isEqualTo(from);
    }

    @Test
    void exceptionCarriesTheTransitionDetails() {
        Creator creator = creatorIn(VerificationStatus.VERIFIED);

        assertThatThrownBy(() -> machine.transition(creator, VerificationStatus.PENDING))
                .isInstanceOfSatisfying(IllegalStateTransitionException.class, e -> {
                    assertThat(e.getEntity()).isEqualTo("Creator");
                    assertThat(e.getFrom()).isEqualTo("VERIFIED");
                    assertThat(e.getTo()).isEqualTo("PENDING");
                });
    }
}
