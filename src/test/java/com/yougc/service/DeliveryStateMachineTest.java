package com.yougc.service;

import com.yougc.entity.Delivery;
import com.yougc.enums.DeliveryStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryStateMachineTest {

    private final DeliveryStateMachine machine = new DeliveryStateMachine();

    private static final Map<DeliveryStatus, Set<DeliveryStatus>> ALLOWED = Map.of(
            DeliveryStatus.PENDING, EnumSet.of(DeliveryStatus.UPLOADED),
            DeliveryStatus.UPLOADED, EnumSet.of(DeliveryStatus.UNDER_REVIEW),
            DeliveryStatus.UNDER_REVIEW, EnumSet.of(DeliveryStatus.APPROVED, DeliveryStatus.REVISION_REQUESTED),
            DeliveryStatus.REVISION_REQUESTED, EnumSet.of(DeliveryStatus.UPLOADED),
            DeliveryStatus.APPROVED, EnumSet.noneOf(DeliveryStatus.class));

    private Delivery deliveryIn(DeliveryStatus status) {
        Delivery d = new Delivery(UUID.randomUUID(), UUID.randomUUID());
        d.applyStatus(status);
        return d;
    }

    @ParameterizedTest
    @EnumSource(DeliveryStatus.class)
    void everyAllowedTransitionWorksAndEveryOtherIsRejected(DeliveryStatus from) {
        for (DeliveryStatus to : DeliveryStatus.values()) {
            Delivery delivery = deliveryIn(from);
            if (ALLOWED.get(from).contains(to)) {
                assertThat(machine.transition(delivery, to)).isEqualTo(from);
                assertThat(delivery.getStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> machine.transition(delivery, to)).isInstanceOf(IllegalStateTransitionException.class);
                assertThat(delivery.getStatus()).isEqualTo(from);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(DeliveryStatus.class)
    void approvedIsTerminal(DeliveryStatus to) {
        assertThat(machine.canTransition(DeliveryStatus.APPROVED, to)).isFalse();
    }
}
