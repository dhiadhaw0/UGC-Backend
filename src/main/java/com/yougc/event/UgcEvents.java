package com.yougc.event;

import java.math.BigDecimal;
import java.util.UUID;

/** Événements des campagnes UGC (M12), de la logistique (M14) et de leur escrow. */
public final class UgcEvents {

    private UgcEvents() {
    }

    /** Une offre a été envoyée (par la tâche d'envoi en masse). */
    public record CampaignOfferSentEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId) {
    }

    /** Réponse à une offre ; {@code replacementId} : remplaçant proposé après un refus ou une expiration (peut être null). */
    public record OfferRespondedEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId, boolean accepted,
                                      boolean expired, UUID replacementId) {
    }

    /** Le dépôt de la marque est en séquestre : la campagne peut être activée. */
    public record CampaignFundedEvent(UUID campaignId, UUID paymentId) {
    }

    public record CampaignActivatedEvent(UUID campaignId) {
    }

    public record CampaignCancelledEvent(UUID campaignId, UUID cancelledBy, String reason) {
    }

    public record CampaignCompletedEvent(UUID campaignId) {
    }

    /** Litige ouvert sur la part d'un créateur de campagne (par la marque ou par ce créateur). */
    public record CampaignDisputeOpenedEvent(UUID disputeId, UUID campaignId, UUID campaignCreatorId, UUID creatorId, UUID openedBy) {
    }

    public record CampaignDisputeResolvedEvent(UUID disputeId, UUID campaignId, UUID campaignCreatorId, UUID creatorId,
                                               com.yougc.enums.DisputeDecision decision) {
    }

    /** Un créateur est retiré de la campagne après l'activation : sa part du séquestre est remboursée à la marque. */
    public record CampaignCreatorRemovedEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId, String reason) {
    }

    public record ProductShippedEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId) {
    }

    public record ProductReceivedEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId) {
    }

    public record UgcDeliverableSubmittedEvent(UUID campaignId, UUID campaignCreatorId, UUID deliverableId, String type) {
    }

    public record UgcDeliverableApprovedEvent(UUID campaignId, UUID campaignCreatorId, UUID deliverableId, UUID creatorId,
                                              String type, boolean automatic) {
    }

    public record UgcRevisionRequestedEvent(UUID campaignId, UUID campaignCreatorId, UUID deliverableId, UUID creatorId,
                                            int revisionCount) {
    }

    /** La part d'un créateur de campagne a été transférée ; {@code allReleased} : tout le dépôt est libéré. */
    public record CampaignEscrowReleasedEvent(UUID campaignId, UUID paymentId, UUID campaignCreatorId, UUID creatorId,
                                              boolean allReleased) {
    }

    /** Un créateur de campagne doit être relancé : {@code hoursBefore} heures avant son échéance de livraison. */
    public record DeadlineReminderDueEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId, int hoursBefore) {
    }

    /** Nouvel instantané de performances d'un contenu publié (les scores du créateur sont recalculés). */
    public record InsightRecordedEvent(UUID campaignId, UUID campaignCreatorId, UUID creatorId) {
    }

    public record CampaignPaymentRefundedEvent(UUID campaignId, UUID paymentId, BigDecimal amount, boolean full) {
    }
}
