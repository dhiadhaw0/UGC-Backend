package com.yougc.entity;

import com.yougc.enums.CampaignStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Historique append-only des changements de statut d'une campagne UGC. */
@Entity
@Table(name = "ugc_campaign_status_history")
public class UgcCampaignStatusHistory extends BaseEntity {

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false)
    private CampaignStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false)
    private CampaignStatus toStatus;

    @Column(name = "changed_by", updatable = false)
    private UUID changedBy;

    @Column(name = "reason", updatable = false)
    private String reason;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected UgcCampaignStatusHistory() {
        // JPA
    }

    public UgcCampaignStatusHistory(UUID campaignId, CampaignStatus fromStatus, CampaignStatus toStatus, UUID changedBy,
                                    String reason, Instant changedAt) {
        this.campaignId = campaignId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedBy = changedBy;
        this.reason = reason;
        this.changedAt = changedAt;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public CampaignStatus getFromStatus() {
        return fromStatus;
    }

    public CampaignStatus getToStatus() {
        return toStatus;
    }

    public UUID getChangedBy() {
        return changedBy;
    }

    public String getReason() {
        return reason;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
