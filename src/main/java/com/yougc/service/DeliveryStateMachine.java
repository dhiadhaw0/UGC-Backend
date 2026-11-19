package com.yougc.service;

import com.yougc.entity.Delivery;
import com.yougc.enums.DeliveryStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Seule classe autorisée à changer le statut d'une livraison :
 * <pre>
 * PENDING → UPLOADED → UNDER_REVIEW → APPROVED
 * UNDER_REVIEW → REVISION_REQUESTED → UPLOADED (boucle limitée par le plafond de révisions)
 * </pre>
 */
@Component
public class DeliveryStateMachine {

    private static final Map<DeliveryStatus, Set<DeliveryStatus>> ALLOWED = Map.of(
            DeliveryStatus.PENDING, Set.of(DeliveryStatus.UPLOADED),
            DeliveryStatus.UPLOADED, Set.of(DeliveryStatus.UNDER_REVIEW),
            DeliveryStatus.UNDER_REVIEW, Set.of(DeliveryStatus.APPROVED, DeliveryStatus.REVISION_REQUESTED),
            DeliveryStatus.REVISION_REQUESTED, Set.of(DeliveryStatus.UPLOADED),
            DeliveryStatus.APPROVED, Set.of());

    public boolean canTransition(DeliveryStatus from, DeliveryStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public DeliveryStatus transition(Delivery delivery, DeliveryStatus to) {
        DeliveryStatus from = delivery.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Delivery", from, to);
        }
        delivery.applyStatus(to);
        return from;
    }
}
