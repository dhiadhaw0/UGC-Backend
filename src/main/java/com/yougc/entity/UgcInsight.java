package com.yougc.entity;

import com.yougc.enums.InsightSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Instantané des performances d'un contenu publié : le plus récent fait foi, les précédents forment l'historique. */
@Entity
@Table(name = "ugc_insights")
@SQLRestriction("deleted_at is null")
public class UgcInsight extends BaseEntity {

    @Column(name = "campaign_creator_id", nullable = false, updatable = false)
    private UUID campaignCreatorId;

    @Column(name = "post_url", nullable = false, updatable = false)
    private String postUrl;

    @Column(name = "views", nullable = false, updatable = false)
    private long views;

    @Column(name = "likes", nullable = false, updatable = false)
    private long likes;

    @Column(name = "comments", nullable = false, updatable = false)
    private long comments;

    @Column(name = "shares", nullable = false, updatable = false)
    private long shares;

    @Column(name = "saves", nullable = false, updatable = false)
    private long saves;

    @Column(name = "engagement_rate", nullable = false, updatable = false, precision = 7, scale = 4)
    private BigDecimal engagementRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, updatable = false)
    private InsightSource source;

    @Column(name = "fetched_at", nullable = false, updatable = false)
    private Instant fetchedAt;

    protected UgcInsight() {
        // JPA
    }

    public UgcInsight(UUID campaignCreatorId, String postUrl, long views, long likes, long comments, long shares, long saves,
                      BigDecimal engagementRate, InsightSource source, Instant fetchedAt) {
        this.campaignCreatorId = campaignCreatorId;
        this.postUrl = postUrl;
        this.views = views;
        this.likes = likes;
        this.comments = comments;
        this.shares = shares;
        this.saves = saves;
        this.engagementRate = engagementRate;
        this.source = source;
        this.fetchedAt = fetchedAt;
    }

    public UUID getCampaignCreatorId() {
        return campaignCreatorId;
    }

    public String getPostUrl() {
        return postUrl;
    }

    public long getViews() {
        return views;
    }

    public long getLikes() {
        return likes;
    }

    public long getComments() {
        return comments;
    }

    public long getShares() {
        return shares;
    }

    public long getSaves() {
        return saves;
    }

    public BigDecimal getEngagementRate() {
        return engagementRate;
    }

    public InsightSource getSource() {
        return source;
    }

    public Instant getFetchedAt() {
        return fetchedAt;
    }
}
