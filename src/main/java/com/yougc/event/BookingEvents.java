package com.yougc.event;

import java.util.UUID;

/** Événements du cycle de vie d'un booking (chaîne : spec section 7). */
public final class BookingEvents {

    private BookingEvents() {
    }

    /** Booking créé et invitations envoyées (consommé par les notifications, phase 6). */
    public record BookingCreatedEvent(UUID bookingId, UUID brandId) {
    }

    /** Tous les membres ont accepté : le paiement peut être demandé (phase 5). */
    public record MembersAcceptedEvent(UUID bookingId) {
    }

    /** Booking confirmé (membres acceptés et paiement en séquestre) : ouvre le chat. */
    public record BookingConfirmedEvent(UUID bookingId) {
    }

    /** Un créateur a refusé ou laissé expirer son invitation ; {@code replacementMemberId} peut être null. */
    public record CreatorDeclinedEvent(UUID bookingId, UUID memberId, UUID creatorId, UUID replacementMemberId,
                                       boolean expired) {
    }

    public record BookingCancelledEvent(UUID bookingId, UUID cancelledBy, String reason) {
    }
}
