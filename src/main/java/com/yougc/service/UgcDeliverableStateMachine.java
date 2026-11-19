package com.yougc.service;

import com.yougc.entity.UgcDeliverable;
import com.yougc.enums.DeliverableStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Seule classe autorisée à changer le statut d'un contenu de campagne :
 * <pre>
 * PENDING → APPROVED ou REVISION ; REVISION → PENDING (le créateur renvoie un fichier) ; APPROVED est final
 * </pre>
 */
@Component
public class UgcDeliverableStateMachine {

    private static final Map<DeliverableStatus, Set<DeliverableStatus>> ALLOWED = Map.of(
            DeliverableStatus.PENDING, Set.of(DeliverableStatus.APPROVED, DeliverableStatus.REVISION),
            DeliverableStatus.REVISION, Set.of(DeliverableStatus.PENDING),
            DeliverableStatus.APPROVED, Set.of());

    public boolean canTransition(DeliverableStatus from, DeliverableStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** @return l'ancien statut */
    public DeliverableStatus transition(UgcDeliverable deliverable, DeliverableStatus to) {
        DeliverableStatus from = deliverable.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("UgcDeliverable", from, to);
        }
        deliverable.applyStatus(to);
        return from;
    }
}
