package com.yougc.dto;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.CreatorBadge;
import com.yougc.enums.Sector;
import com.yougc.enums.VerificationStatus;
import com.yougc.enums.AvailabilityKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Requêtes d'écriture du module profile (validées par Bean Validation dans les contrôleurs). */
public final class Commands {

    static final String HTTP_URL = "^(https?://\\S+)?$";

    private Commands() {
    }

    /** PUT /brands/me : remplacement complet (les champs absents sont effacés, sauf companyName obligatoire). */
    public record BrandUpdate(
            @NotBlank @Size(max = 200) String companyName,
            @Size(max = 100) String industry,
            @Size(max = 300) @Pattern(regexp = HTTP_URL, message = "must be an http(s) URL") String website,
            @Size(max = 5000) String description,
            @Size(max = 500) @Pattern(regexp = HTTP_URL, message = "must be an http(s) URL") String logoUrl,
            @Size(max = 200) String location,
            @Size(max = 50) Map<String, Object> targetGeo,
            @Size(max = 50) Map<String, Object> targetAge,
            @Size(max = 50) Map<String, Object> targetGender,
            @PositiveOrZero @Digits(integer = 10, fraction = 3) BigDecimal defaultBudget,
            @Pattern(regexp = "^[A-Za-z]{3}$", message = "must be a 3-letter ISO currency code") String currency) {
    }

    /** PUT /creators/me : remplacement complet du profil éditable. */
    public record CreatorUpdate(
            @NotBlank @Size(max = 100) String displayName,
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_.]{3,30}$", message = "must be 3-30 characters: letters, digits, '_' or '.'") String username,
            @Size(max = 2000) String bio,
            @NotNull CreativeRole primaryRole,
            Set<CreativeRole> secondaryRoles,
            @Size(max = 200) String location,
            @Pattern(regexp = "^([A-Za-z]{2})?$", message = "must be a 2-letter ISO country code") String country,
            BudgetTier budgetTier,
            @PositiveOrZero @Digits(integer = 10, fraction = 3) BigDecimal rateMin,
            @PositiveOrZero @Digits(integer = 10, fraction = 3) BigDecimal rateMax,
            @Pattern(regexp = "^[A-Za-z]{3}$", message = "must be a 3-letter ISO currency code") String currency,
            @NotNull Boolean available,
            @Size(max = 500) @Pattern(regexp = HTTP_URL, message = "must be an http(s) URL") String portfolioUrl,
            @Min(0) @Max(80) Integer experienceYears) {
    }

    /** POST /creators/me/portfolio/presign */
    public record PresignRequest(
            @NotBlank @Size(max = 100) String contentType,
            @NotNull @Min(1) Long sizeBytes) {
    }

    /** POST /creators/me/portfolio : enregistre un fichier déjà envoyé via l'URL pré-signée. */
    public record PortfolioItemCreate(
            @NotBlank @Size(max = 500) String storageKey,
            @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @Min(0) Integer position) {
    }

    public record AvailabilityEntry(
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate,
            @NotNull AvailabilityKind kind) {
    }

    /** PUT /creators/me/availability : remplace tout le calendrier. */
    public record AvailabilityUpdate(@NotNull @Size(max = 100) List<@Valid @NotNull AvailabilityEntry> entries) {
    }

    /** PUT /admin/creators/{id}/withholding-exemption : exonère (true) ou rétablit la retenue à la source (false). */
    public record WithholdingExemptionRequest(@NotNull Boolean exempt) {
    }

    /** POST /admin/creators/{id}/verify : décision VERIFIED ou REJECTED. */
    public record VerifyCreatorRequest(
            @NotNull VerificationStatus decision,
            @Size(max = 1000) String reason) {
    }

    /** Critères de GET /creators (tous optionnels). */
    public record CreatorSearchCriteria(
            CreativeRole role,
            String country,
            BudgetTier budgetTier,
            @PositiveOrZero BigDecimal minRate,
            @PositiveOrZero BigDecimal maxRate,
            Boolean available,
            LocalDate availableFrom,
            LocalDate availableTo,
            @Size(max = 100) String q,
            @Size(max = 40) String skill,
            @Pattern(regexp = "^([a-z]{2})?$", message = "must be a 2-letter lowercase ISO 639-1 code") String language,
            Sector sector,
            @Min(1) @Max(365) Integer maxTurnaroundDays,
            @DecimalMin("0") @DecimalMax("5") BigDecimal minRating,
            CreatorBadge badge) {
    }
}
