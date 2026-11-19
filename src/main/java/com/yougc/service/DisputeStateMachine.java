package com.yougc.service;

import com.yougc.entity.Dispute;
import com.yougc.enums.DisputeDecision;
import com.yougc.enums.DisputeStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/** Seule classe autorisée à changer le statut d'un litige : OPEN → UNDER_REVIEW → décision ; OPEN → décision. */
@Component
public class DisputeStateMachine {

    private static final Set<DisputeStatus> DECISIONS =
            Set.of(DisputeStatus.RESOLVED_BRAND, DisputeStatus.RESOLVED_CREATOR, DisputeStatus.SPLIT);

    private static final Map<DisputeStatus, Set<DisputeStatus>> ALLOWED = Map.of(
            DisputeStatus.OPEN, Set.of(DisputeStatus.UNDER_REVIEW, DisputeStatus.RESOLVED_BRAND,
                    DisputeStatus.RESOLVED_CREATOR, DisputeStatus.SPLIT),
            DisputeStatus.UNDER_REVIEW, DECISIONS,
            DisputeStatus.RESOLVED_BRAND, Set.of(),
            DisputeStatus.RESOLVED_CREATOR, Set.of(),
            DisputeStatus.SPLIT, Set.of());

    public boolean canTransition(DisputeStatus from, DisputeStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public DisputeStatus transition(Dispute dispute, DisputeStatus to) {
        DisputeStatus from = dispute.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Dispute", from, to);
        }
        dispute.applyStatus(to);
        return from;
    }

    public static DisputeStatus statusOf(DisputeDecision decision) {
        return switch (decision) {
            case BRAND -> DisputeStatus.RESOLVED_BRAND;
            case CREATOR -> DisputeStatus.RESOLVED_CREATOR;
            case SPLIT -> DisputeStatus.SPLIT;
        };
    }
}
