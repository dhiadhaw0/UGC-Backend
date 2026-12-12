package com.yougc.dto;

import com.yougc.enums.PaymentStatus;
import com.yougc.enums.SubscriptionStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Formules d'abonnement des marques et commission variable (E4). */
public final class SubscriptionDtos {

    private SubscriptionDtos() {
    }

    /** Création d'une formule (admin). {@code currency} : celle de la plateforme si absente. */
    public record SubscriptionPlanCreateRequest(@NotBlank @Size(max = 40) @Pattern(regexp = "[a-z0-9][a-z0-9_-]*") String code,
                                    @NotBlank @Size(max = 80) String name, @Size(max = 500) String description,
                                    @NotNull @DecimalMin(value = "0.001") BigDecimal monthlyPrice, String currency,
                                    @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal commissionPercent,
                                    Integer sortOrder) {
    }

    /** Modification d'une formule : le code et la devise ne changent pas ; une période déjà payée garde ses valeurs. */
    public record SubscriptionPlanUpdateRequest(@NotBlank @Size(max = 80) String name, @Size(max = 500) String description,
                                    @NotNull @DecimalMin(value = "0.001") BigDecimal monthlyPrice,
                                    @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal commissionPercent,
                                    Integer sortOrder, @NotNull Boolean active) {
    }

    public record SubscriptionPlanView(UUID id, String code, String name, String description, BigDecimal monthlyPrice, String currency,
                           BigDecimal commissionPercent, boolean active, int sortOrder) {
    }

    public record SubscribeRequest(@NotNull UUID planId) {
    }

    /** Paiement d'une période : même contrat que le paiement d'une réservation (secret client à confirmer). */
    public record SubscriptionPayView(UUID subscriptionId, UUID paymentId, String paymentIntentId, String clientSecret,
                                      BigDecimal amount, String currency, PaymentStatus status) {
    }

    /** Une période d'abonnement (payée ou en cours de paiement). */
    public record SubscriptionView(UUID id, UUID planId, String planName, SubscriptionStatus status, BigDecimal price,
                                   String currency, BigDecimal commissionPercent, Instant periodStart, Instant periodEnd,
                                   Instant paidAt) {
    }

    /**
     * Situation d'une marque : la période active (ou {@code null}), la commission qui s'applique à ses prochains
     * paiements et la commission standard (sans formule), toutes deux calculées par le serveur.
     */
    public record MySubscriptionView(SubscriptionView current, SubscriptionView next, BigDecimal effectiveCommissionPercent,
                                     BigDecimal standardCommissionPercent) {
    }

    /** Ligne de la liste admin : qui est abonné à quoi. */
    public record BrandSubscriptionRow(UUID id, UUID brandId, String companyName, UUID planId, String planName,
                                       SubscriptionStatus status, BigDecimal price, String currency,
                                       BigDecimal commissionPercent, Instant periodStart, Instant periodEnd) {
    }
}
