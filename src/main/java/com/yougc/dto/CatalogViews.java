package com.yougc.dto;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CampaignSize;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProductionCategory;
import com.yougc.enums.ProductionComplexity;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Vues du référentiel (catalogue, tailles de campagne, fourchettes de tarifs). */
public final class CatalogViews {

    private CatalogViews() {
    }

    public record DefaultRoleView(CreativeRole role, boolean required, int quantity) {
    }

    public record SizeRoleView(CreativeRole role, int quantity) {
    }

    public record ProductionTypeView(UUID id, String name, ProductionCategory category,
                                     ProductionComplexity complexity, String description, boolean campaign,
                                     boolean active, List<BookingMode> bookingModes,
                                     List<DefaultRoleView> defaultRoles) {
    }

    public record CampaignSizeView(UUID id, CampaignSize size, BigDecimal minBudget, BigDecimal maxBudget,
                                   int minPhotos, int maxPhotos, int minVideos, int maxVideos, String description,
                                   String currency, List<SizeRoleView> roles) {
    }

    public record RateRangeView(CreativeRole role, BudgetTier budgetTier, BigDecimal minRate, BigDecimal maxRate,
                                String currency) {
    }
}
