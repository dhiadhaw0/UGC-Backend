package com.yougc.entity;

import com.yougc.enums.FilePurpose;
import com.yougc.enums.FileScanStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Fichier déposé dans le stockage objet et son statut d'analyse antivirus (table {@code files}). */
@Entity
@Table(name = "files")
@SQLRestriction("deleted_at is null")
public class StoredFile extends BaseEntity {

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Column(name = "mime_type", nullable = false, updatable = false)
    private String mimeType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, updatable = false)
    private FilePurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "scan_status", nullable = false)
    private FileScanStatus scanStatus;

    @Column(name = "scan_signature")
    private String scanSignature;

    @Column(name = "scan_attempts", nullable = false)
    private int scanAttempts;

    @Column(name = "scanned_at")
    private Instant scannedAt;

    protected StoredFile() {
        // JPA
    }

    public StoredFile(UUID ownerId, String storageKey, String mimeType, long sizeBytes, FilePurpose purpose,
                      FileScanStatus scanStatus, String scanSignature, Instant scannedAt) {
        this.ownerId = ownerId;
        this.storageKey = storageKey;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.purpose = purpose;
        this.scanStatus = scanStatus;
        this.scanSignature = scanSignature;
        this.scannedAt = scannedAt;
    }

    /** Résultat définitif de l'analyse. */
    public void recordScan(FileScanStatus status, String signature, Instant now) {
        this.scanStatus = status;
        this.scanSignature = signature;
        this.scannedAt = now;
        this.scanAttempts++;
    }

    /** Échec d'analyse : le fichier reste en attente jusqu'à {@code maxAttempts} échecs, puis passe en ERROR. */
    public void recordFailure(String reason, int maxAttempts, Instant now) {
        this.scanAttempts++;
        this.scanSignature = reason == null ? null : reason.substring(0, Math.min(reason.length(), 200));
        if (this.scanAttempts >= maxAttempts) {
            this.scanStatus = FileScanStatus.ERROR;
            this.scannedAt = now;
        }
    }

    /** Remet le fichier dans la file d'analyse (relance par un administrateur). */
    public void requeue() {
        this.scanStatus = FileScanStatus.PENDING;
        this.scanAttempts = 0;
        this.scanSignature = null;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public FilePurpose getPurpose() {
        return purpose;
    }

    public FileScanStatus getScanStatus() {
        return scanStatus;
    }

    public String getScanSignature() {
        return scanSignature;
    }

    public int getScanAttempts() {
        return scanAttempts;
    }

    public Instant getScannedAt() {
        return scannedAt;
    }
}
