package com.yougc.service;

import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCampaignStatusHistory;
import com.yougc.enums.CampaignStatus;
import com.yougc.exception.IllegalStateTransitionException;
import com.yougc.repository.UgcCampaignStatusHistoryRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Seule classe autorisée à changer le statut d'une campagne UGC (spec section 6) ; chaque changement écrit une ligne
 * dans {@code ugc_campaign_status_history}.
 * <pre>
 * SETUP → MATCHING → ACTIVE → REVIEWING → COMPLETED ; CANCELLED possible avant COMPLETED
 * </pre>
 */
@Component
public class UgcCampaignStateMachine {

    private static final Map<CampaignStatus, Set<CampaignStatus>> ALLOWED = Map.of(
            CampaignStatus.SETUP, Set.of(CampaignStatus.MATCHING, CampaignStatus.CANCELLED),
            CampaignStatus.MATCHING, Set.of(CampaignStatus.ACTIVE, CampaignStatus.CANCELLED),
            CampaignStatus.ACTIVE, Set.of(CampaignStatus.REVIEWING, CampaignStatus.CANCELLED),
            CampaignStatus.REVIEWING, Set.of(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED),
            CampaignStatus.COMPLETED, Set.of(),
            CampaignStatus.CANCELLED, Set.of());

    private final UgcCampaignStatusHistoryRepository history;
    private final Clock clock;

    public UgcCampaignStateMachine(UgcCampaignStatusHistoryRepository history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    public boolean canTransition(CampaignStatus from, CampaignStatus to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** Écrit l'historique de création (null → SETUP). */
    public void recordCreation(UgcCampaign campaign, UUID changedBy) {
        history.save(new UgcCampaignStatusHistory(campaign.getId(), null, campaign.getStatus(), changedBy, "Campaign created", clock.instant()));
    }

    /** @return l'ancien statut */
    public CampaignStatus transition(UgcCampaign campaign, CampaignStatus to, UUID changedBy, String reason) {
        CampaignStatus from = campaign.getStatus();
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("UgcCampaign", from, to);
        }
        campaign.applyStatus(to);
        history.save(new UgcCampaignStatusHistory(campaign.getId(), from, to, changedBy, reason, clock.instant()));
        return from;
    }
}
