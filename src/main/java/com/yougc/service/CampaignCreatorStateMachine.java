package com.yougc.service;

import com.yougc.entity.CampaignCreator;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Seule classe autorisée à changer le statut d'un créateur de campagne :
 * <pre>
 * PENDING → ACCEPTED → DELIVERED → PAID
 * PENDING → DECLINED (refus ou offre expirée) → REPLACED (un remplaçant a été proposé)
 * PENDING → REPLACED (offre retirée au financement de la campagne, ou annulation)
 * ACCEPTED → REMOVED (retiré après l'activation : sa part du séquestre est remboursée à la marque)
 * </pre>
 */
@Component
public class CampaignCreatorStateMachine {

    private static final Map<CreatorCampaignStatus, Set<CreatorCampaignStatus>> ALLOWED = Map.of(
            CreatorCampaignStatus.PENDING, Set.of(CreatorCampaignStatus.ACCEPTED, CreatorCampaignStatus.DECLINED, CreatorCampaignStatus.REPLACED),
            CreatorCampaignStatus.ACCEPTED, Set.of(CreatorCampaignStatus.DELIVERED, CreatorCampaignStatus.REMOVED),
            CreatorCampaignStatus.DECLINED, Set.of(CreatorCampaignStatus.REPLACED),
            CreatorCampaignStatus.REPLACED, Set.of(),
            CreatorCampaignStatus.DELIVERED, Set.of(CreatorCampaignStatus.PAID),
            CreatorCampaignStatus.PAID, Set.of(),
            CreatorCampaignStatus.REMOVED, Set.of());

    public boolean canTransition(CreatorCampaignStatus from, CreatorCampaignStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** @return l'ancien statut */
    public CreatorCampaignStatus transition(CampaignCreator creator, CreatorCampaignStatus to) {
        CreatorCampaignStatus from = creator.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("CampaignCreator", from, to);
        }
        creator.applyStatus(to);
        return from;
    }
}
