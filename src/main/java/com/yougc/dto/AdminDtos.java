package com.yougc.dto;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.DisputeDecision;
import com.yougc.enums.DisputeStatus;
import com.yougc.enums.PaymentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTO du back-office : paiements, litiges, tableau de bord, tarifs, journal d'audit, avis. */
public final class AdminDtos {

    private AdminDtos() {
    }

    public record AdminPaymentView(UUID id, UUID bookingId, UUID brandId, BigDecimal amount, BigDecimal platformFee,
                                   String currency, PaymentStatus status, Instant paidAt, BigDecimal escrowBalance) {
    }

    /** {@code bookingId} ou {@code campaignCreatorId} : exactement un des deux est renseigné. */
    public record DisputeView(UUID id, UUID bookingId, UUID openedBy, String reason, DisputeStatus status,
                              String resolution, Instant resolvedAt, Instant createdAt, UUID campaignCreatorId) {
    }

    /** POST /bookings/{id}/disputes */
    public record OpenDisputeRequest(@NotBlank @Size(max = 4000) String reason) {
    }

    /**
     * POST /admin/disputes/{id}/resolve : BRAND (remboursement complet du séquestre), CREATOR (libération complète)
     * ou SPLIT (la marque récupère {@code brandSharePercent} % du séquestre, le reste est libéré aux créateurs).
     */
    public record ResolveDisputeRequest(
            @NotNull DisputeDecision decision,
            @NotBlank @Size(max = 4000) String resolution,
            @DecimalMin(value = "0.01") @DecimalMax(value = "99.99") BigDecimal brandSharePercent) {
    }

    public record DashboardView(Map<String, Long> usersByType, long creatorsPendingVerification,
                                Map<String, Long> bookingsByStatus, Map<String, Long> paymentsByStatus,
                                BigDecimal escrowedAmount, BigDecimal releasedAmount, BigDecimal platformRevenue,
                                BigDecimal refundedAmount, long openDisputes) {
    }

    public record RateRangeUpdate(@NotNull CreativeRole role, @NotNull BudgetTier budgetTier,
                                  @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 3) BigDecimal minRate,
                                  @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 3) BigDecimal maxRate) {
    }

    /** PUT /admin/rate-ranges : met à jour (ou crée) les fourchettes listées. */
    public record RateRangesUpdate(@NotEmpty @Size(max = 100) List<@Valid @NotNull RateRangeUpdate> ranges) {
    }

    public record SettingUpdate(@NotBlank @Size(max = 500) String value) {
    }

    public record SettingView(String key, String value) {
    }

    public record AuditLogView(UUID id, UUID actorId, String action, String entityType, UUID entityId,
                               Map<String, Object> before, Map<String, Object> after, Instant createdAt) {
    }

    /** POST /bookings/{id}/reviews : la marque note un créateur (creatorId), un créateur note la marque. */
    public record ReviewRequest(UUID creatorId,
                                @NotNull @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(5) Integer rating,
                                @Size(max = 2000) String comment) {
    }

    public record ReviewView(UUID id, UUID bookingId, UUID reviewerId, UUID revieweeId, int rating, String comment,
                             Instant createdAt, String reply, Instant repliedAt) {
    }
}
