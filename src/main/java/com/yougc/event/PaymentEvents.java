package com.yougc.event;

import java.math.BigDecimal;
import java.util.UUID;

/** Événements du paiement et de l'escrow (chaîne : spec section 7). */
public final class PaymentEvents {

    private PaymentEvents() {
    }

    /** Les fonds de la marque sont en séquestre : le booking peut être confirmé. */
    public record PaymentEscrowedEvent(UUID bookingId, UUID paymentId) {
    }

    /** La part d'un créateur a été transférée ; {@code allReleased} : tout le séquestre est libéré. */
    public record EscrowReleasedEvent(UUID bookingId, UUID paymentId, UUID creatorId, boolean allReleased) {
    }

    /** Un pourboire ou un bonus a été payé et versé aussitôt au créateur (pas de séquestre). */
    public record GratuityPaidEvent(UUID gratuityId, UUID paymentId, UUID creatorId) {
    }

    public record PaymentRefundedEvent(UUID bookingId, UUID paymentId, BigDecimal amount, boolean full) {
    }
}
