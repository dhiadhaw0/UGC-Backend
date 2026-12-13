package com.yougc.entity;

import com.yougc.enums.BudgetTier;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.CreatorBadge;
import com.yougc.enums.CreatorTier;
import com.yougc.enums.Sector;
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
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashSet;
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

    @Column(name = "verified_at")
    private Instant verifiedAt;

    /** Exonéré de la retenue à la source (décidé par l'admin, sur justificatif). */
    @Column(name = "withholding_exempt", nullable = false)
    private boolean withholdingExempt;

    @Column(name = "rating_avg", nullable = false, precision = 3, scale = 2)
    private BigDecimal ratingAvg = BigDecimal.ZERO;

    @Column(name = "rating_count", nullable = false)
    private int ratingCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier")
    private CreatorTier tier;

    @Column(name = "intro_video_url")
    private String introVideoUrl;

    @Column(name = "turnaround_days")
    private Integer turnaroundDays;

    // chargées à la demande (la recherche liste beaucoup de créateurs) ; lues dans une transaction de service
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "creator_skills", joinColumns = @JoinColumn(name = "creator_id"))
    @Column(name = "skill", nullable = false)
    @OrderBy
    @BatchSize(size = 100)
    private Set<String> skills = new LinkedHashSet<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "creator_languages", joinColumns = @JoinColumn(name = "creator_id"))
    @Column(name = "language", nullable = false)
    @OrderBy
    @BatchSize(size = 100)
    private Set<String> languages = new LinkedHashSet<>();

    /** Badges stockés pour filtrer la recherche (rafraîchis par {@code BadgeRefreshService}). */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "creator_badges", joinColumns = @JoinColumn(name = "creator_id"))
    @Column(name = "badge", nullable = false)
    @Enumerated(EnumType.STRING)
    @BatchSize(size = 100)
    private Set<CreatorBadge> badges = EnumSet.noneOf(CreatorBadge.class);

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "creator_sectors", joinColumns = @JoinColumn(name = "creator_id"))
    @Column(name = "sector", nullable = false)
    @Enumerated(EnumType.STRING)
    @BatchSize(size = 100)
    private Set<Sector> sectors = EnumSet.noneOf(Sector.class);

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

    /** Enrichissement du profil par le créateur (le reste du profil se modifie par {@link #update}). */
    public void updateEnrichment(Set<String> skills, Set<String> languages, Set<Sector> sectors,
                                 String introVideoUrl, Integer turnaroundDays) {
        this.skills.clear();
        this.skills.addAll(skills);
        this.languages.clear();
        this.languages.addAll(languages);
        this.sectors.clear();
        this.sectors.addAll(sectors);
        this.introVideoUrl = introVideoUrl;
        this.turnaroundDays = turnaroundDays;
    }

    /** Appelé uniquement par {@code CreatorVerificationStateMachine}. */
    public void applyVerificationStatus(VerificationStatus status) {
        this.verificationStatus = status;
        if (status == VerificationStatus.VERIFIED && this.verifiedAt == null) {
            this.verifiedAt = Instant.now(); // première validation seulement : base de l'estimation du délai
        }
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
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

    /** Appelé uniquement par {@code BadgeRefreshService}. */
    public void replaceBadges(Set<CreatorBadge> computed) {
        this.badges.retainAll(computed);
        this.badges.addAll(computed);
    }

    public Set<CreatorBadge> getBadges() {
        return badges;
    }

    public String getIntroVideoUrl() {
        return introVideoUrl;
    }

    public Integer getTurnaroundDays() {
        return turnaroundDays;
    }

    public Set<String> getSkills() {
        return skills;
    }

    public Set<String> getLanguages() {
        return languages;
    }

    public Set<Sector> getSectors() {
        return sectors;
    }

    public boolean isWithholdingExempt() {
        return withholdingExempt;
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
