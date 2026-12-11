package com.yougc.entity;

import com.yougc.enums.CreatorCampaignStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Participation d'un créateur à une campagne : prix, Brand Fit, offre (mise en file, envoyée, expirante),
 * échéance de livraison. Statut : seul {@code CampaignCreatorStateMachine} le change.
 */
@Entity
@Table(name = "campaign_creators")
@SQLRestriction("deleted_at is null")
public class CampaignCreator extends VersionedEntity {

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private CreatorCampaignStatus status = CreatorCampaignStatus.PENDING;

    @Column(name = "price", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal price;

    @Column(name = "estimated_views", nullable = false)
    private long estimatedViews;

    @Column(name = "brand_fit_score", nullable = false, precision = 5, scale = 4)
    private BigDecimal brandFitScore;

    @Column(name = "delivery_deadline")
    private Instant deliveryDeadline;

    @Column(name = "offer_queued_at")
    private Instant offerQueuedAt;

    @Column(name = "offered_at")
    private Instant offeredAt;

    @Column(name = "offer_expires_at")
    private Instant offerExpiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "replaced_by_id")
    private UUID replacedById;

    @Column(name = "last_reminder_hours")
    private Integer lastReminderHours;

    protected CampaignCreator() {
        // JPA
    }

    public CampaignCreator(UUID campaignId, UUID creatorId, BigDecimal price, long estimatedViews, BigDecimal brandFitScore) {
        this.campaignId = campaignId;
        this.creatorId = creatorId;
        this.price = price;
        this.estimatedViews = estimatedViews;
        this.brandFitScore = brandFitScore;
    }

    /** Appelé uniquement par {@code CampaignCreatorStateMachine}. */
    public void applyStatus(CreatorCampaignStatus status) {
        this.status = status;
    }

    public void queueOffer(Instant at) {
        if (offerQueuedAt == null) {
            this.offerQueuedAt = at;
        }
    }

    public void sendOffer(Instant at, Instant expiresAt) {
        this.offeredAt = at;
        this.offerExpiresAt = expiresAt;
    }

    public void respond(Instant at) {
        this.respondedAt = at;
    }

    public void markReplacedBy(UUID replacementId) {
        this.replacedById = replacementId;
    }

    public void scheduleDeadline(Instant deadline) {
        this.deliveryDeadline = deadline;
        this.lastReminderHours = null;
    }

    public void recordReminder(int hours) {
        this.lastReminderHours = hours;
    }

    public boolean isOfferSent() {
        return offeredAt != null;
    }

    public boolean isOfferExpiredAt(Instant now) {
        return offerExpiresAt != null && !now.isBefore(offerExpiresAt);
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public CreatorCampaignStatus getStatus() {
        return status;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public long getEstimatedViews() {
        return estimatedViews;
    }

    public BigDecimal getBrandFitScore() {
        return brandFitScore;
    }

    public Instant getDeliveryDeadline() {
        return deliveryDeadline;
    }

    public Instant getOfferQueuedAt() {
        return offerQueuedAt;
    }

    public Instant getOfferedAt() {
        return offeredAt;
    }

    public Instant getOfferExpiresAt() {
        return offerExpiresAt;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    public UUID getReplacedById() {
        return replacedById;
    }

    public Integer getLastReminderHours() {
        return lastReminderHours;
    }
}
