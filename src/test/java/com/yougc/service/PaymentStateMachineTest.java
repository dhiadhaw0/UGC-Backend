package com.yougc.service;

import com.yougc.entity.Payment;
import com.yougc.enums.PaymentStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

    private final PaymentStateMachine machine = new PaymentStateMachine();

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = Map.of(
            PaymentStatus.PENDING, EnumSet.of(PaymentStatus.ESCROWED, PaymentStatus.FAILED),
            PaymentStatus.ESCROWED, EnumSet.of(PaymentStatus.PARTIALLY_RELEASED, PaymentStatus.RELEASED, PaymentStatus.REFUNDED),
            PaymentStatus.PARTIALLY_RELEASED, EnumSet.of(PaymentStatus.RELEASED, PaymentStatus.REFUNDED),
            PaymentStatus.RELEASED, EnumSet.noneOf(PaymentStatus.class),
            PaymentStatus.REFUNDED, EnumSet.noneOf(PaymentStatus.class),
            PaymentStatus.FAILED, EnumSet.noneOf(PaymentStatus.class));

    private Payment paymentIn(PaymentStatus status) {
        Payment p = new Payment(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("800.00"), new BigDecimal("120.00"), "EUR");
        p.applyStatus(status);
        return p;
    }

    @ParameterizedTest
    @EnumSource(PaymentStatus.class)
    void everyAllowedTransitionWorksAndEveryOtherIsRejected(PaymentStatus from) {
        for (PaymentStatus to : PaymentStatus.values()) {
            Payment payment = paymentIn(from);
            if (ALLOWED.get(from).contains(to)) {
                assertThat(machine.transition(payment, to)).isEqualTo(from);
                assertThat(payment.getStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> machine.transition(payment, to)).as(from + " -> " + to)
                        .isInstanceOf(IllegalStateTransitionException.class);
                assertThat(payment.getStatus()).isEqualTo(from);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"RELEASED", "REFUNDED", "FAILED"})
    void terminalStatesNeverMove(PaymentStatus terminal) {
        for (PaymentStatus to : PaymentStatus.values()) {
            assertThat(machine.canTransition(terminal, to)).isFalse();
        }
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"RELEASED", "REFUNDED", "FAILED", "PARTIALLY_RELEASED"})
    void moneyCanOnlyBeEscrowedFromPending(PaymentStatus from) {
        assertThat(machine.canTransition(from, PaymentStatus.ESCROWED)).isFalse();
    }
}
