package com.yougc.entity;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.ProposalStatus;
import com.yougc.util.Currencies;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

/** Proposition de campagne (taille S/M/L) : budget, description des livrables, moodboard. */
@Entity
@Table(name = "campaign_proposals")
@SQLRestriction("deleted_at is null")
public class CampaignProposal extends BaseEntity {

    @Column(name = "brief_id", nullable = false, updatable = false)
    private UUID briefId;

    @Column(name = "campaign_size_id", nullable = false, updatable = false)
    private UUID campaignSizeId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "budget_tier")
    private BudgetTier budgetTier;

    @Column(name = "moodboard_url")
    private String moodboardUrl;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 3)
    private BigDecimal totalCost;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "deliverables_description")
    private String deliverablesDescription;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ProposalStatus status = ProposalStatus.PENDING;

    protected CampaignProposal() {
        // JPA
    }

    public CampaignProposal(UUID briefId, UUID campaignSizeId, String name, BudgetTier budgetTier,
                            BigDecimal totalCost, String deliverablesDescription) {
        this.briefId = briefId;
        this.campaignSizeId = campaignSizeId;
        this.name = name;
        this.budgetTier = budgetTier;
        this.totalCost = totalCost;
        this.deliverablesDescription = deliverablesDescription;
    }

    /** Appelé uniquement par {@code ProposalStateMachine}. */
    public void applyStatus(ProposalStatus status) {
        this.status = status;
    }

    public UUID getBriefId() {
        return briefId;
    }

    public UUID getCampaignSizeId() {
        return campaignSizeId;
    }

    public String getName() {
        return name;
    }

    public BudgetTier getBudgetTier() {
        return budgetTier;
    }

    public String getMoodboardUrl() {
        return moodboardUrl;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDeliverablesDescription() {
        return deliverablesDescription;
    }

    public ProposalStatus getStatus() {
        return status;
    }
}
