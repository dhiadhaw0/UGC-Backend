package com.yougc.service;

import com.yougc.entity.Creator;
import com.yougc.enums.VerificationStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/** Seule classe autorisée à changer le statut de vérification d'un créateur. */
@Component
public class CreatorVerificationStateMachine {

    private static final Map<VerificationStatus, Set<VerificationStatus>> ALLOWED = Map.of(
            VerificationStatus.PENDING, Set.of(VerificationStatus.VERIFIED, VerificationStatus.REJECTED),
            VerificationStatus.VERIFIED, Set.of(VerificationStatus.REJECTED),
            VerificationStatus.REJECTED, Set.of(VerificationStatus.VERIFIED));

    public boolean canTransition(VerificationStatus from, VerificationStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** @return l'ancien statut */
    public VerificationStatus transition(Creator creator, VerificationStatus to) {
        VerificationStatus from = creator.getVerificationStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Creator", from, to);
        }
        creator.applyVerificationStatus(to);
        return from;
    }
}
