package com.yougc.dto;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.CreatorTier;
import com.yougc.enums.MediaType;
import com.yougc.enums.VerificationStatus;
import com.yougc.enums.AvailabilityKind;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Vues de lecture du module profile (records ; jamais d'entité JPA dans l'API). */
public final class Views {

    private Views() {
    }

    public record BrandView(UUID id, String companyName, String industry, String website, String description,
                            String logoUrl, String location, Map<String, Object> targetGeo,
                            Map<String, Object> targetAge, Map<String, Object> targetGender,
                            BigDecimal defaultBudget, String currency) {
    }

    /** Version allégée pour les listes et la recherche. */
    public record CreatorSummaryView(UUID id, String displayName, String username, CreativeRole primaryRole,
                                     Set<CreativeRole> secondaryRoles, String location, String country,
                                     BudgetTier budgetTier, BigDecimal rateMin, BigDecimal rateMax, String currency,
                                     boolean available, Integer experienceYears, BigDecimal ratingAvg,
                                     int ratingCount, CreatorTier tier, VerificationStatus verificationStatus,
                                     String coverUrl) {
        /** Même résumé avec une couverture (la première image saine du portfolio, absente sinon). */
        public CreatorSummaryView withCover(String cover) {
            return new CreatorSummaryView(id, displayName, username, primaryRole, secondaryRoles, location, country, budgetTier,
                    rateMin, rateMax, currency, available, experienceYears, ratingAvg, ratingCount, tier, verificationStatus, cover);
        }
    }

    public record CreatorView(UUID id, String displayName, String username, String bio, CreativeRole primaryRole,
                              Set<CreativeRole> secondaryRoles, String location, String country,
                              BudgetTier budgetTier, BigDecimal rateMin, BigDecimal rateMax, String currency,
                              boolean available, String portfolioUrl, Integer experienceYears,
                              BigDecimal ratingAvg, int ratingCount, CreatorTier tier,
                              VerificationStatus verificationStatus,
                              List<PortfolioItemView> portfolio, List<AvailabilityView> availability) {
    }

    public record PortfolioItemView(UUID id, String mediaUrl, MediaType mediaType, String title,
                                    String description, int position) {
    }

    public record AvailabilityView(LocalDate startDate, LocalDate endDate, AvailabilityKind kind) {
    }

    /** Vue back-office : profil créateur + e-mail du compte. */
    public record AdminCreatorView(UUID id, UUID userId, String displayName, String username,
                                   CreativeRole primaryRole, String country, BudgetTier budgetTier,
                                   BigDecimal rateMin, BigDecimal rateMax, String currency,
                                   VerificationStatus verificationStatus, boolean withholdingExempt,
                                   Instant createdAt) {
    }
}
