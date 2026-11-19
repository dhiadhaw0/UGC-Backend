package com.yougc.entity;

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

@Entity
@Table(name = "delivery_files")
@SQLRestriction("deleted_at is null")
public class DeliveryFile extends BaseEntity {

    @Column(name = "delivery_id", nullable = false, updatable = false)
    private UUID deliveryId;

    @Column(name = "file_url", nullable = false, updatable = false)
    private String fileUrl;

    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "file_type", nullable = false, updatable = false)
    private DeliverableType fileType;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false, updatable = false)
    private MediaType mediaType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt;

    protected DeliveryFile() {
        // JPA
    }

    public DeliveryFile(UUID deliveryId, String fileUrl, String storageKey, DeliverableType fileType,
                        MediaType mediaType, long sizeBytes, Instant uploadedAt) {
        this.deliveryId = deliveryId;
        this.fileUrl = fileUrl;
        this.storageKey = storageKey;
        this.fileType = fileType;
        this.mediaType = mediaType;
        this.sizeBytes = sizeBytes;
        this.uploadedAt = uploadedAt;
    }

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public String getFileUrl() {
        return fileUrl;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public DeliverableType getFileType() {
        return fileType;
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }
}
