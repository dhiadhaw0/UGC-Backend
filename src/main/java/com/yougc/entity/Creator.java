package com.yougc.entity;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.CreatorTier;
import com.yougc.enums.VerificationStatus;
import com.yougc.util.Currencies;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "creators")
public class Creator extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "username", nullable = false)
    private String username;

    @Column(name = "bio")
    private String bio;

    @Enumerated(EnumType.STRING)
    @Column(name = "primary_role", nullable = false)
    private CreativeRole primaryRole;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "creator_secondary_roles", joinColumns = @JoinColumn(name = "creator_id"))
    @Column(name = "role", nullable = false)
    @Enumerated(EnumType.STRING)
    @BatchSize(size = 100)
    private Set<CreativeRole> secondaryRoles = EnumSet.noneOf(CreativeRole.class);

    @Column(name = "location")
    private String location;

    @Column(name = "country", length = 2)
    private String country;

    @Enumerated(EnumType.STRING)
    @Column(name = "budget_tier")
    private BudgetTier budgetTier;

    @Column(name = "rate_min", precision = 12, scale = 3)
    private BigDecimal rateMin;

    @Column(name = "rate_max", precision = 12, scale = 3)
    private BigDecimal rateMax;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "is_available", nullable = false)
    private boolean available = true;

    @Column(name = "portfolio_url")
    private String portfolioUrl;

    @Column(name = "experience_years")
    private Integer experienceYears;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false)
    private VerificationStatus verificationStatus = VerificationStatus.PENDING;

    @Column(name = "rating_avg", nullable = false, precision = 3, scale = 2)
    private BigDecimal ratingAvg = BigDecimal.ZERO;

    @Column(name = "rating_count", nullable = false)
    private int ratingCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier")
    private CreatorTier tier;

    protected Creator() {
        // JPA
    }

    public Creator(UUID userId, String displayName, String username, CreativeRole primaryRole) {
        this.userId = userId;
        this.displayName = displayName;
        this.username = username;
        this.primaryRole = primaryRole;
    }

    /** Mise à jour par le créateur lui-même (le statut de vérification, la note et le tier ne se modifient pas ici). */
    public void update(String displayName, String username, String bio, CreativeRole primaryRole,
                       Set<CreativeRole> secondaryRoles, String location, String country, BudgetTier budgetTier,
                       BigDecimal rateMin, BigDecimal rateMax, String currency, boolean available,
                       String portfolioUrl, Integer experienceYears) {
        this.displayName = displayName;
        this.username = username;
        this.bio = bio;
        this.primaryRole = primaryRole;
        this.secondaryRoles.clear();
        this.secondaryRoles.addAll(secondaryRoles);
        this.location = location;
        this.country = country;
        this.budgetTier = budgetTier;
        this.rateMin = rateMin;
        this.rateMax = rateMax;
        if (currency != null) {
            this.currency = currency;
        }
        this.available = available;
        this.portfolioUrl = portfolioUrl;
        this.experienceYears = experienceYears;
    }

    /** Appelé uniquement par {@code CreatorVerificationStateMachine}. */
    public void applyVerificationStatus(VerificationStatus status) {
        this.verificationStatus = status;
    }

    /** Note moyenne et nombre d'avis (recalculés par ReviewService). */
    public void applyRating(BigDecimal average, int count) {
        this.ratingAvg = average;
        this.ratingCount = count;
    }

    /** Tier de notoriété (NANO à CELEB), déduit des vues moyennes du profil UGC. */
    public void applyTier(CreatorTier tier) {
        this.tier = tier;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getUsername() {
        return username;
    }

    public String getBio() {
        return bio;
    }

    public CreativeRole getPrimaryRole() {
        return primaryRole;
    }

    public Set<CreativeRole> getSecondaryRoles() {
        return secondaryRoles;
    }

    public String getLocation() {
        return location;
    }

    public String getCountry() {
        return country;
    }

    public BudgetTier getBudgetTier() {
        return budgetTier;
    }

    public BigDecimal getRateMin() {
        return rateMin;
    }

    public BigDecimal getRateMax() {
        return rateMax;
    }

    public String getCurrency() {
        return currency;
    }

    public boolean isAvailable() {
        return available;
    }

    public String getPortfolioUrl() {
        return portfolioUrl;
    }

    public Integer getExperienceYears() {
        return experienceYears;
    }

    public VerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public BigDecimal getRatingAvg() {
        return ratingAvg;
    }

    public int getRatingCount() {
        return ratingCount;
    }

    public CreatorTier getTier() {
        return tier;
    }
}
