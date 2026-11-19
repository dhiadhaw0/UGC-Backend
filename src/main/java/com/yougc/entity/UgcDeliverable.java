package com.yougc.entity;

import com.yougc.enums.DeliverableStatus;
import com.yougc.enums.DeliverableType;
import com.yougc.enums.MediaType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/**
 * Contenu livré par un créateur de campagne (DRAFT, FINAL ou RAW). Un DRAFT et un FINAL au plus par créateur : après
 * une révision, le créateur renvoie un fichier dans le même emplacement (le compteur de révisions est conservé).
 */
@Entity
@Table(name = "ugc_deliverables")
@SQLRestriction("deleted_at is null")
public class UgcDeliverable extends VersionedEntity {

    @Column(name = "campaign_creator_id", nullable = false, updatable = false)
    private UUID campaignCreatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false)
    private DeliverableType type;

    @Column(name = "file_url", nullable = false)
    private String fileUrl;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false)
    private MediaType mediaType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private DeliverableStatus status = DeliverableStatus.PENDING;

    @Column(name = "revision_count", nullable = false)
    private int revisionCount;

    @Column(name = "review_comment")
    private String reviewComment;

    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    protected UgcDeliverable() {
        // JPA
    }

    public UgcDeliverable(UUID campaignCreatorId, DeliverableType type, String fileUrl, String storageKey,
                          MediaType mediaType, long sizeBytes, Instant uploadedAt) {
        this.campaignCreatorId = campaignCreatorId;
        this.type = type;
        this.fileUrl = fileUrl;
        this.storageKey = storageKey;
        this.mediaType = mediaType;
        this.sizeBytes = sizeBytes;
        this.uploadedAt = uploadedAt;
    }

    /** Nouveau fichier après une révision. */
    public void replaceFile(String fileUrl, String storageKey, MediaType mediaType, long sizeBytes, Instant at) {
        this.fileUrl = fileUrl;
        this.storageKey = storageKey;
        this.mediaType = mediaType;
        this.sizeBytes = sizeBytes;
        this.uploadedAt = at;
    }

    /** Appelé uniquement par {@code UgcDeliverableStateMachine}. */
    public void applyStatus(DeliverableStatus status) {
        this.status = status;
    }

    public void recordReview(String comment, Instant at) {
        this.reviewComment = comment;
        this.reviewedAt = at;
    }

    public void incrementRevisions() {
        this.revisionCount++;
    }

    public UUID getCampaignCreatorId() {
        return campaignCreatorId;
    }

    public DeliverableType getType() {
        return type;
    }

    public String getFileUrl() {
        return fileUrl;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public DeliverableStatus getStatus() {
        return status;
    }

    public int getRevisionCount() {
        return revisionCount;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }
}
