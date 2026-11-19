package com.yougc.service;

import com.yougc.entity.Brief;
import com.yougc.enums.BriefStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/** Seule classe autorisée à changer le statut d'un brief. */
@Component
public class BriefStateMachine {

    private static final Map<BriefStatus, Set<BriefStatus>> ALLOWED = Map.of(
            BriefStatus.DRAFT, Set.of(BriefStatus.SUBMITTED, BriefStatus.CANCELLED),
            BriefStatus.SUBMITTED, Set.of(BriefStatus.MATCHED, BriefStatus.CANCELLED),
            BriefStatus.MATCHED, Set.of(BriefStatus.BOOKED, BriefStatus.CANCELLED),
            BriefStatus.BOOKED, Set.of(),
            BriefStatus.CANCELLED, Set.of());

    public boolean canTransition(BriefStatus from, BriefStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** @return l'ancien statut */
    public BriefStatus transition(Brief brief, BriefStatus to) {
        BriefStatus from = brief.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Brief", from, to);
        }
        brief.applyStatus(to);
        return from;
    }
}
