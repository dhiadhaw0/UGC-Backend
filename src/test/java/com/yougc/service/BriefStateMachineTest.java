package com.yougc.service;

import com.yougc.entity.Brief;
import com.yougc.enums.BriefStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BriefStateMachineTest {

    private final BriefStateMachine machine = new BriefStateMachine();

    private Brief briefIn(BriefStatus status) {
        Brief b = new Brief(UUID.randomUUID());
        b.applyStatus(status);
        return b;
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,SUBMITTED", "DRAFT,CANCELLED", "SUBMITTED,MATCHED", "SUBMITTED,CANCELLED",
            "MATCHED,BOOKED", "MATCHED,CANCELLED"})
    void allowedTransitions(BriefStatus from, BriefStatus to) {
        Brief brief = briefIn(from);

        assertThat(machine.transition(brief, to)).isEqualTo(from);
        assertThat(brief.getStatus()).isEqualTo(to);
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,DRAFT", "DRAFT,MATCHED", "DRAFT,BOOKED", "SUBMITTED,DRAFT", "SUBMITTED,BOOKED",
            "SUBMITTED,SUBMITTED", "MATCHED,DRAFT", "MATCHED,SUBMITTED", "BOOKED,CANCELLED", "BOOKED,DRAFT",
            "CANCELLED,DRAFT", "CANCELLED,SUBMITTED", "CANCELLED,CANCELLED"})
    void forbiddenTransitionsThrowAndLeaveTheStatusUnchanged(BriefStatus from, BriefStatus to) {
        Brief brief = briefIn(from);

        assertThatThrownBy(() -> machine.transition(brief, to)).isInstanceOf(IllegalStateTransitionException.class);
        assertThat(brief.getStatus()).isEqualTo(from);
    }
}
