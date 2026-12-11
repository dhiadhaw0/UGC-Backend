package com.yougc.entity;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.ProposalSource;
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

/** Équipe proposée pour un brief (règles, IA ou admin ; ou panier BUILD de la marque). */
@Entity
@Table(name = "suggested_teams")
@SQLRestriction("deleted_at is null")
public class SuggestedTeam extends BaseEntity {

    @Column(name = "brief_id", nullable = false, updatable = false)
    private UUID briefId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 3)
    private BigDecimal totalCost;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Enumerated(EnumType.STRING)
    @Column(name = "budget_tier")
    private BudgetTier budgetTier;

    @Column(name = "moodboard_url")
    private String moodboardUrl;

    @Column(name = "score", precision = 5, scale = 4)
    private BigDecimal score;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ProposalStatus status = ProposalStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "generated_by", nullable = false, updatable = false)
    private ProposalSource generatedBy;

    protected SuggestedTeam() {
        // JPA
    }

    public SuggestedTeam(UUID briefId, String name, String description, BigDecimal totalCost, BudgetTier budgetTier,
                         String moodboardUrl, BigDecimal score, ProposalSource generatedBy) {
        this.briefId = briefId;
        this.name = name;
        this.description = description;
        this.totalCost = totalCost;
        this.budgetTier = budgetTier;
        this.moodboardUrl = moodboardUrl;
        this.score = score;
        this.generatedBy = generatedBy;
    }

    public void replaceContent(String description, BigDecimal totalCost, BigDecimal score) {
        this.description = description;
        this.totalCost = totalCost;
        this.score = score;
    }

    /** Appelé uniquement par {@code ProposalStateMachine}. */
    public void applyStatus(ProposalStatus status) {
        this.status = status;
    }

    public UUID getBriefId() {
        return briefId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public String getCurrency() {
        return currency;
    }

    public BudgetTier getBudgetTier() {
        return budgetTier;
    }

    public String getMoodboardUrl() {
        return moodboardUrl;
    }

    public BigDecimal getScore() {
        return score;
    }

    public ProposalStatus getStatus() {
        return status;
    }

    public ProposalSource getGeneratedBy() {
        return generatedBy;
    }
}
