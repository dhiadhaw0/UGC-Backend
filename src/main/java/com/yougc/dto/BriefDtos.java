package com.yougc.dto;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BriefStatus;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CampaignSize;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** DTO du Smart Brief. */
public final class BriefDtos {

    private BriefDtos() {
    }

    /**
     * Les 5 réponses (objectif, style, lieu, timeline, budget) + type, mode de réservation et taille de campagne.
     * Tous les champs sont optionnels : un brouillon se sauvegarde étape par étape, les champs absents
     * (null) restent inchangés. La complétude est vérifiée à la soumission.
     */
    public record BriefRequest(
            UUID productionTypeId,
            @Size(max = 2000) String objective,
            @Size(max = 2000) String style,
            @Size(max = 200) String location,
            LocalDate timelineStart,
            LocalDate timelineEnd,
            BudgetTier budgetTier,
            @Positive @Digits(integer = 10, fraction = 2) BigDecimal budgetAmount,
            CampaignSize campaignSize,
            BookingMode bookingMode) {
    }

    public record BriefView(UUID id, UUID brandId, UUID productionTypeId, String objective, String style,
                            String location, LocalDate timelineStart, LocalDate timelineEnd, BudgetTier budgetTier,
                            BigDecimal budgetAmount, String currency, CampaignSize campaignSize,
                            BookingMode bookingMode, BriefStatus status, Instant createdAt, Instant updatedAt) {
    }
}
