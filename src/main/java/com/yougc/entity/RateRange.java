package com.yougc.entity;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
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

/** Fourchette de prix d'un rôle pour un palier de budget (table rate_ranges). */
@Entity
@Table(name = "rate_ranges")
@SQLRestriction("deleted_at is null")
public class RateRange extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private CreativeRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "budget_tier", nullable = false)
    private BudgetTier budgetTier;

    @Column(name = "min_rate", nullable = false, precision = 12, scale = 3)
    private BigDecimal minRate;

    @Column(name = "max_rate", nullable = false, precision = 12, scale = 3)
    private BigDecimal maxRate;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    protected RateRange() {
        // JPA
    }

    public RateRange(CreativeRole role, BudgetTier budgetTier, BigDecimal minRate, BigDecimal maxRate) {
        this.role = role;
        this.budgetTier = budgetTier;
        this.minRate = minRate;
        this.maxRate = maxRate;
    }

    public void updateBounds(BigDecimal minRate, BigDecimal maxRate) {
        this.minRate = minRate;
        this.maxRate = maxRate;
    }

    public boolean contains(BigDecimal rate) {
        return rate != null && rate.compareTo(minRate) >= 0 && rate.compareTo(maxRate) <= 0;
    }

    public CreativeRole getRole() {
        return role;
    }

    public BudgetTier getBudgetTier() {
        return budgetTier;
    }

    public BigDecimal getMinRate() {
        return minRate;
    }

    public BigDecimal getMaxRate() {
        return maxRate;
    }

    public String getCurrency() {
        return currency;
    }
}
