package com.yougc.service;

import com.yougc.entity.Payment;
import com.yougc.enums.PaymentStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Seule classe autorisée à changer le statut d'un paiement :
 * <pre>
 * PENDING → ESCROWED → PARTIALLY_RELEASED → RELEASED
 * ESCROWED | PARTIALLY_RELEASED → REFUNDED ; PENDING → FAILED
 * ESCROWED → RELEASED est aussi autorisé (booking à un seul créateur : tout est libéré d'un coup)
 * </pre>
 */
@Component
public class PaymentStateMachine {

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = Map.of(
            PaymentStatus.PENDING, Set.of(PaymentStatus.ESCROWED, PaymentStatus.FAILED),
            PaymentStatus.ESCROWED, Set.of(PaymentStatus.PARTIALLY_RELEASED, PaymentStatus.RELEASED, PaymentStatus.REFUNDED),
            PaymentStatus.PARTIALLY_RELEASED, Set.of(PaymentStatus.RELEASED, PaymentStatus.REFUNDED),
            PaymentStatus.RELEASED, Set.of(),
            PaymentStatus.REFUNDED, Set.of(),
            PaymentStatus.FAILED, Set.of());

    public boolean canTransition(PaymentStatus from, PaymentStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** @return l'ancien statut */
    public PaymentStatus transition(Payment payment, PaymentStatus to) {
        PaymentStatus from = payment.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Payment", from, to);
        }
        payment.applyStatus(to);
        return from;
    }
}
