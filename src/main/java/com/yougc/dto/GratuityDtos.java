package com.yougc.dto;

import com.yougc.enums.GratuityKind;
import com.yougc.enums.GratuityStatus;
import com.yougc.enums.PaymentStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Pourboires et bonus : un paiement distinct, libéré aussitôt au créateur d'une réservation terminée. */
public final class GratuityDtos {

    private GratuityDtos() {
    }

    public record GratuityCreateRequest(@NotNull UUID creatorId, @NotNull GratuityKind kind,
                                        @NotNull @DecimalMin(value = "0.001") BigDecimal amount,
                                        @Size(max = 300) String message) {
    }

    /**
     * Réponse de {@code POST /bookings/{id}/gratuities} : le client confirme avec la feuille de la passerelle grâce au
     * {@code clientSecret}, puis relit {@code GET /gratuities/{id}} jusqu'à {@code PAID}.
     */
    public record GratuityPayView(UUID gratuityId, UUID paymentId, String paymentIntentId, String clientSecret,
                                  BigDecimal amount, String currency, PaymentStatus status) {
    }

    public record GratuityView(UUID id, UUID bookingId, UUID creatorId, String creatorName, GratuityKind kind,
                               BigDecimal amount, String currency, String message, GratuityStatus status, Instant paidAt,
                               Instant createdAt) {
    }
}
