package com.yougc.dto;

import com.yougc.enums.BookingMode;
import com.yougc.enums.BriefStatus;
import com.yougc.enums.BudgetTier;
import com.yougc.enums.CampaignSize;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.ProposalSource;
import com.yougc.enums.ProposalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO du matching : équipes suggérées, panier BUILD, équipes sur mesure, propositions de campagne. */
public final class MatchingDtos {

    private MatchingDtos() {
    }

    public record MemberSelection(@NotNull UUID creatorId, @NotNull CreativeRole role) {
    }

    /** POST /briefs/{id}/team : le panier BUILD (remplace le panier précédent). */
    public record BasketRequest(@NotEmpty @Size(max = 8) List<@Valid @NotNull MemberSelection> members) {
    }

    /** POST /admin/briefs/{id}/curated-teams : équipe sur mesure rédigée par un admin, avec moodboard. */
    public record CuratedTeamRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 4000) String description,
            @Pattern(regexp = "^(https?://\\S+)?$", message = "must be an http(s) URL") @Size(max = 600) String moodboardUrl,
            @NotEmpty @Size(max = 8) List<@Valid @NotNull MemberSelection> members) {
    }

    public record TeamMemberView(UUID creatorId, String displayName, String username, CreativeRole role,
                                 BigDecimal rate, String location, BigDecimal ratingAvg, int ratingCount) {
    }

    public record TeamView(UUID id, UUID briefId, String name, String description, BigDecimal totalCost,
                           String currency, BudgetTier budgetTier, String moodboardUrl, BigDecimal score,
                           ProposalStatus status, ProposalSource generatedBy, List<TeamMemberView> members) {
    }

    /** Panier BUILD : l'équipe + le total en direct comparé au budget du brief. */
    public record BasketView(TeamView team, BigDecimal briefBudget, BigDecimal remaining, boolean withinBudget) {
    }

    public record CampaignProposalView(UUID id, UUID briefId, CampaignSize campaignSize, String name,
                                       BudgetTier budgetTier, String moodboardUrl, BigDecimal totalCost,
                                       String currency, String deliverablesDescription, ProposalStatus status) {
    }

    /** Vue back-office d'un brief à traiter (mode CURATED). */
    public record AdminBriefView(UUID id, UUID brandId, UUID productionTypeId, String objective, String style,
                                 String location, LocalDate timelineStart, LocalDate timelineEnd,
                                 BudgetTier budgetTier, BigDecimal budgetAmount, CampaignSize campaignSize,
                                 BookingMode bookingMode, BriefStatus status, Instant createdAt) {
    }
}
