package com.yougc.entity;

import com.yougc.enums.CreatorTier;
import com.yougc.enums.SocialPlatform;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Profil UGC d'un créateur : réseau, audience et tarif (modifiables par lui) ; scores de performance et de fiabilité
 * (calculés par la plateforme, jamais modifiables par le créateur).
 */
@Entity
@Table(name = "ugc_creator_profiles")
@SQLRestriction("deleted_at is null")
public class UgcCreatorProfile extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "handle", nullable = false)
    private String handle;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false)
    private SocialPlatform platform;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false)
    private CreatorTier tier;

    @Column(name = "avg_views", nullable = false)
    private long avgViews;

    @Column(name = "engagement_rate", nullable = false, precision = 5, scale = 4)
    private BigDecimal engagementRate = BigDecimal.ZERO;

    @Column(name = "posting_frequency", nullable = false, precision = 5, scale = 2)
    private BigDecimal postingFrequency = BigDecimal.ZERO;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "audience_geo", nullable = false)
    private Map<String, Double> audienceGeo = new HashMap<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "audience_age", nullable = false)
    private Map<String, Double> audienceAge = new HashMap<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "audience_gender", nullable = false)
    private Map<String, Double> audienceGender = new HashMap<>();

    @Column(name = "performance_score", nullable = false, precision = 5, scale = 2)
    private BigDecimal performanceScore = BigDecimal.valueOf(50);

    @Column(name = "reliability_score", nullable = false, precision = 5, scale = 2)
    private BigDecimal reliabilityScore = BigDecimal.valueOf(100);

    @Column(name = "acceptance_rate", nullable = false, precision = 5, scale = 4)
    private BigDecimal acceptanceRate = BigDecimal.ONE;

    @Column(name = "delivery_time_days")
    private Integer deliveryTimeDays;

    @Column(name = "price_per_video", nullable = false, precision = 12, scale = 2)
    private BigDecimal pricePerVideo;

    @Column(name = "accepts_gifted", nullable = false)
    private boolean acceptsGifted;

    @Column(name = "accepts_paid", nullable = false)
    private boolean acceptsPaid = true;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    protected UgcCreatorProfile() {
        // JPA
    }

    public UgcCreatorProfile(UUID creatorId) {
        this.creatorId = creatorId;
    }

    public void update(String handle, SocialPlatform platform, CreatorTier tier, long avgViews, BigDecimal engagementRate,
                       BigDecimal postingFrequency, Map<String, Double> audienceGeo, Map<String, Double> audienceAge,
                       Map<String, Double> audienceGender, BigDecimal pricePerVideo, boolean acceptsGifted,
                       boolean acceptsPaid, Instant syncedAt) {
        this.handle = handle;
        this.platform = platform;
        this.tier = tier;
        this.avgViews = avgViews;
        this.engagementRate = engagementRate;
        this.postingFrequency = postingFrequency;
        this.audienceGeo = audienceGeo;
        this.audienceAge = audienceAge;
        this.audienceGender = audienceGender;
        this.pricePerVideo = pricePerVideo;
        this.acceptsGifted = acceptsGifted;
        this.acceptsPaid = acceptsPaid;
        this.lastSyncedAt = syncedAt;
    }

    /** Scores calculés par la plateforme (UgcScoreService). */
    public void applyScores(BigDecimal performance, BigDecimal reliability, BigDecimal acceptance, Integer deliveryDays) {
        this.performanceScore = performance;
        this.reliabilityScore = reliability;
        this.acceptanceRate = acceptance;
        this.deliveryTimeDays = deliveryDays;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getHandle() {
        return handle;
    }

    public SocialPlatform getPlatform() {
        return platform;
    }

    public CreatorTier getTier() {
        return tier;
    }

    public long getAvgViews() {
        return avgViews;
    }

    public BigDecimal getEngagementRate() {
        return engagementRate;
    }

    public BigDecimal getPostingFrequency() {
        return postingFrequency;
    }

    public Map<String, Double> getAudienceGeo() {
        return audienceGeo;
    }

    public Map<String, Double> getAudienceAge() {
        return audienceAge;
    }

    public Map<String, Double> getAudienceGender() {
        return audienceGender;
    }

    public BigDecimal getPerformanceScore() {
        return performanceScore;
    }

    public BigDecimal getReliabilityScore() {
        return reliabilityScore;
    }

    public BigDecimal getAcceptanceRate() {
        return acceptanceRate;
    }

    public Integer getDeliveryTimeDays() {
        return deliveryTimeDays;
    }

    public BigDecimal getPricePerVideo() {
        return pricePerVideo;
    }

    public boolean isAcceptsGifted() {
        return acceptsGifted;
    }

    public boolean isAcceptsPaid() {
        return acceptsPaid;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
    }
}
