package com.yougc.dto;

import com.yougc.enums.BookingMode;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.ProductionComplexity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Gestion du catalogue par l'administration : types de production, tailles de campagne, lecture des paramètres. */
public final class AdminCatalogDtos {

    private AdminCatalogDtos() {
    }

    /** Un paramètre métier tel qu'il est enregistré (lecture seule ici ; l'écriture reste {@code PUT /admin/settings/{key}}). */
    public record SettingEntry(String key, String value, String description, Instant updatedAt) {
    }

    public record DefaultRoleRequest(@NotNull CreativeRole role, boolean required, @Min(1) @Max(50) int quantity) {
    }

    /**
     * Création ou modification d'un type de production. La catégorie décide aussi s'il s'agit d'une campagne
     * ({@code CAMPAIGN_PRODUCTION}) : ce caractère ne change plus après la création.
     */
    public record ProductionTypeRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull ProductionCategory category,
            @NotNull ProductionComplexity complexity,
            @Size(max = 2000) String description,
            @NotNull Boolean active,
            @NotEmpty List<@NotNull BookingMode> bookingModes,
            @NotEmpty @Size(max = 30) List<@Valid @NotNull DefaultRoleRequest> defaultRoles) {
    }

    public record SizeRoleRequest(@NotNull CreativeRole role, @Min(1) @Max(50) int quantity) {
    }

    /** Modification d'une taille de campagne (S, M ou L ne changent pas de lettre). */
    public record CampaignSizeRequest(
            @NotNull @DecimalMin("0") BigDecimal minBudget,
            @NotNull @DecimalMin("0") BigDecimal maxBudget,
            @Min(0) @Max(10000) int minPhotos,
            @Min(0) @Max(10000) int maxPhotos,
            @Min(0) @Max(10000) int minVideos,
            @Min(0) @Max(10000) int maxVideos,
            @Size(max = 2000) String description,
            @Size(min = 3, max = 3) String currency,
            @NotEmpty @Size(max = 30) List<@Valid @NotNull SizeRoleRequest> roles) {
    }
}
