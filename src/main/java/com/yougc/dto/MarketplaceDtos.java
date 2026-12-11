package com.yougc.dto;

import com.yougc.enums.ApplicationStatus;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.CreatorTier;
import com.yougc.enums.GigPackageTier;
import com.yougc.enums.GigStatus;
import com.yougc.enums.JobStatus;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.QuoteStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * DTO de la place de marché : missions et candidatures, services au forfait, devis. Les montants sont en EUR
 * (devise unique tant que la décision sur l'argent n'est pas prise) ; l'app n'additionne ni ne calcule rien.
 */
public final class MarketplaceDtos {

    private MarketplaceDtos() {
    }

    /** Fiche courte d'un créateur, pour la marque qui compare des candidatures, des services ou des devis. */
    public record MarketplaceCreatorView(UUID id, String displayName, String username, CreativeRole primaryRole,
                                     String location, CreatorTier tier, BigDecimal ratingAvg, int ratingCount) {
    }

    // ------------------------------------------------------------------ missions

    public record JobRequest(
            @NotBlank @Size(max = 160) String title,
            @NotBlank @Size(max = 4000) String description,
            CreativeRole requiredRole,
            ProductionCategory category,
            @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal budgetMin,
            @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal budgetMax,
            @Size(max = 120) String location,
            Boolean remote,
            LocalDate applyUntil,
            LocalDate dueDate) {
    }

    /** {@code applicationCount} : pour la marque propriétaire seulement ; {@code myApplication} : pour le créateur seulement. */
    public record JobView(UUID id, UUID brandId, String brandName, String title, String description,
                          CreativeRole requiredRole, ProductionCategory category, BigDecimal budgetMin,
                          BigDecimal budgetMax, String currency, String location, boolean remote, LocalDate applyUntil,
                          LocalDate dueDate, JobStatus status, Long applicationCount, ApplicationView myApplication,
                          UUID bookingId, Instant createdAt) {
    }

    public record ApplyRequest(
            @NotNull @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal price,
            @NotNull @Min(1) @Max(365) Integer deliveryDays,
            @NotBlank @Size(max = 2000) String message) {
    }

    public record ApplicationView(UUID id, UUID jobId, String jobTitle, JobStatus jobStatus, String brandName,
                                  MarketplaceCreatorView creator, BigDecimal price, String currency, int deliveryDays,
                                  String message, ApplicationStatus status, UUID bookingId, Instant createdAt) {
    }

    // ------------------------------------------------------------------ services au forfait

    public record PackageRequest(
            @NotNull GigPackageTier tier,
            @NotBlank @Size(max = 80) String name,
            @NotBlank @Size(max = 1000) String description,
            @NotNull @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal price,
            @NotNull @Min(1) @Max(365) Integer deliveryDays,
            @NotNull @Min(0) @Max(10) Integer revisions) {
    }

    public record GigRequest(
            @NotBlank @Size(max = 160) String title,
            @NotBlank @Size(max = 4000) String description,
            @NotNull CreativeRole role,
            ProductionCategory category,
            @NotEmpty @Size(max = 3) @Valid List<PackageRequest> packages) {
    }

    public record PackageView(UUID id, GigPackageTier tier, String name, String description, BigDecimal price,
                              String currency, int deliveryDays, int revisions) {
    }

    /** {@code fromPrice} : la formule la moins chère (affichage des cartes) ; {@code ordersCount} : commandes passées. */
    public record GigView(UUID id, MarketplaceCreatorView creator, String title, String description, CreativeRole role,
                          ProductionCategory category, GigStatus status, List<PackageView> packages,
                          BigDecimal fromPrice, String currency, long ordersCount, Instant createdAt) {
    }

    public record OrderGigRequest(@NotNull UUID packageId, @Size(max = 2000) String requirements) {
    }

    /** La commande a créé une réservation : on la paie, on discute et on livre depuis la réservation. */
    public record GigOrderView(UUID id, UUID gigId, UUID packageId, UUID bookingId, BigDecimal price, String currency,
                               int deliveryDays, Instant createdAt) {
    }

    // ------------------------------------------------------------------ devis

    public record QuoteRequest(
            @NotNull UUID creatorId,
            @NotBlank @Size(max = 160) String title,
            @NotBlank @Size(max = 4000) String description,
            @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal budgetHint) {
    }

    public record QuoteOfferRequest(
            @NotNull @DecimalMin("0.01") @DecimalMax("9999999.99") BigDecimal price,
            @NotNull @Min(1) @Max(365) Integer deliveryDays,
            @Size(max = 2000) String message,
            @Min(1) @Max(30) Integer validDays) {
    }

    /** {@code status} est l'état effectif : une offre dont la validité est passée apparaît EXPIRED. */
    public record QuoteView(UUID id, UUID brandId, String brandName, MarketplaceCreatorView creator, String title,
                            String description, BigDecimal budgetHint, QuoteStatus status, BigDecimal price,
                            String currency, Integer deliveryDays, String offerMessage, Instant offerExpiresAt,
                            UUID bookingId, UUID conversationId, Instant createdAt) {
    }
}
