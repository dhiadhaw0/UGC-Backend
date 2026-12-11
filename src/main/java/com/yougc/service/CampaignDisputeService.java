package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.AdminDtos.DisputeView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.Dispute;
import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.DisputeDecision;
import com.yougc.enums.DisputeStatus;
import com.yougc.enums.UserType;
import com.yougc.event.UgcEvents.CampaignCreatorRemovedEvent;
import com.yougc.event.UgcEvents.CampaignDisputeOpenedEvent;
import com.yougc.event.UgcEvents.CampaignDisputeResolvedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.DisputeRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Litiges d'une campagne UGC (M12) : la marque ou un créateur conteste la part d'un créateur tant qu'elle est en séquestre.
 * Seule cette part est gelée (les autres créateurs continuent à livrer et à être payés) ; l'administrateur tranche : la
 * marque est remboursée (le créateur est retiré), le créateur est payé, ou la part est partagée.
 */
@Service
public class CampaignDisputeService {

    static final Set<DisputeStatus> OPEN = EnumSet.of(DisputeStatus.OPEN, DisputeStatus.UNDER_REVIEW);
    private static final Set<CampaignStatus> OPEN_CAMPAIGN = EnumSet.of(CampaignStatus.ACTIVE, CampaignStatus.REVIEWING);

    private final DisputeRepository disputes;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcCampaignService campaigns;
    private final CampaignCreatorStateMachine creatorMachine;
    private final EscrowService escrow;
    private final ApplicationEventPublisher events;

    public CampaignDisputeService(DisputeRepository disputes, CampaignCreatorRepository campaignCreators, UgcCampaignService campaigns,
                                  CampaignCreatorStateMachine creatorMachine, EscrowService escrow, ApplicationEventPublisher events) {
        this.disputes = disputes;
        this.campaignCreators = campaignCreators;
        this.campaigns = campaigns;
        this.creatorMachine = creatorMachine;
        this.escrow = escrow;
        this.events = events;
    }

    /** La marque propriétaire de la campagne, ou le créateur concerné, ouvre un litige sur sa part. */
    @Transactional
    public DisputeView open(Actor actor, UUID campaignCreatorId, String reason) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand or the creator concerned opens a dispute");
        }
        UgcCampaignService.Participation p = campaigns.participation(actor, campaignCreatorId, true); // 404 si ce n'est pas la sienne
        UgcCampaign campaign = p.campaign();
        CampaignCreator cc = p.creator();
        if (!OPEN_CAMPAIGN.contains(campaign.getStatus())) {
            throw new ConflictException("CAMPAIGN_NOT_ACTIVE", "A dispute can only be opened on an active campaign (status " + campaign.getStatus() + ")");
        }
        if (cc.getStatus() != CreatorCampaignStatus.ACCEPTED) {
            throw new ConflictException("NOTHING_IN_ESCROW", "This creator's share is no longer in escrow (status " + cc.getStatus() + ")");
        }
        if (disputes.existsByCampaignCreatorIdAndStatusIn(campaignCreatorId, OPEN)) {
            throw new ConflictException("DISPUTE_ALREADY_OPEN", "A dispute is already open on this creator's share");
        }
        Dispute saved = disputes.saveAndFlush(Dispute.forCampaignCreator(campaignCreatorId, actor.userId(), reason));
        events.publishEvent(new CampaignDisputeOpenedEvent(saved.getId(), campaign.getId(), campaignCreatorId, cc.getCreatorId(), actor.userId()));
        return DisputeService.toView(saved);
    }

    /** Litiges sur la part d'un créateur, du plus récent au plus ancien : marque de la campagne, créateur concerné ou admin. */
    @Transactional(readOnly = true)
    public List<DisputeView> listFor(Actor actor, UUID campaignCreatorId) {
        campaigns.participation(actor, campaignCreatorId, false); // 404 si ce n'est ni sa campagne ni sa part
        return disputes.findByCampaignCreatorIdOrderByCreatedAtDesc(campaignCreatorId).stream()
                .map(DisputeService::toView).toList();
    }

    /** La part de ce créateur est-elle gelée par un litige ouvert ? */
    @Transactional(readOnly = true)
    public boolean isFrozen(UUID campaignCreatorId) {
        return disputes.existsByCampaignCreatorIdAndStatusIn(campaignCreatorId, OPEN);
    }

    /**
     * Applique la décision de l'administrateur (le litige est déjà résolu et enregistré par {@link DisputeService}) :
     * BRAND = la part est remboursée et le créateur retiré ; CREATOR = la part est libérée et le créateur payé ; SPLIT =
     * la marque récupère {@code brandSharePercent} % de la part, le reste est libéré.
     */
    @Transactional
    public void settle(Dispute dispute, DisputeDecision decision, BigDecimal brandSharePercent, UUID adminId) {
        UgcCampaignService.Participation p = campaigns.participation(new Actor(adminId, UserType.ADMIN), dispute.getCampaignCreatorId(), true);
        CampaignCreator cc = p.creator();
        UUID campaignId = p.campaign().getId();
        EscrowService.CreatorSettlement outcome = escrow.settleCampaignCreatorDispute(dispute.getId(), campaignId, cc.getCreatorId(),
                decision, brandSharePercent, adminId);
        if (cc.getStatus() == CreatorCampaignStatus.ACCEPTED) {
            switch (outcome) {
                case REFUNDED -> creatorMachine.transition(cc, CreatorCampaignStatus.REMOVED);
                case RELEASED -> {
                    creatorMachine.transition(cc, CreatorCampaignStatus.DELIVERED);
                    creatorMachine.transition(cc, CreatorCampaignStatus.PAID);
                }
                case NONE -> { /* la part n'était plus en séquestre (campagne annulée) : rien à régler */ }
            }
        }
        campaignCreators.flush();
        campaigns.refreshProgress(campaignId);
        events.publishEvent(new CampaignDisputeResolvedEvent(dispute.getId(), campaignId, cc.getId(), cc.getCreatorId(), decision));
        if (outcome == EscrowService.CreatorSettlement.REFUNDED) {
            events.publishEvent(new CampaignCreatorRemovedEvent(campaignId, cc.getId(), cc.getCreatorId(), "Dispute resolved in favour of the brand"));
        }
    }
}
