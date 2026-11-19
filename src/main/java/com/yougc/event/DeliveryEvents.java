package com.yougc.event;

import com.yougc.enums.DisputeDecision;

import java.util.UUID;

/** Événements de livraison, d'avis et de litige. */
public final class DeliveryEvents {

    private DeliveryEvents() {
    }

    public record DeliverySubmittedEvent(UUID bookingId, UUID deliveryId, UUID creatorId) {
    }

    /** {@code automatic} : approbation automatique après le délai sans réponse de la marque. */
    public record DeliveryApprovedEvent(UUID bookingId, UUID deliveryId, UUID creatorId, boolean automatic) {
    }

    public record RevisionRequestedEvent(UUID bookingId, UUID deliveryId, UUID creatorId, int revisionCount) {
    }

    public record DisputeOpenedEvent(UUID disputeId, UUID bookingId, UUID openedBy) {
    }

    public record DisputeResolvedEvent(UUID disputeId, UUID bookingId, DisputeDecision decision) {
    }

    public record ReviewPostedEvent(UUID bookingId, UUID revieweeUserId, int rating) {
    }
}
