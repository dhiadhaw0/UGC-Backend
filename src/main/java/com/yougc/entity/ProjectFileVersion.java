package com.yougc.entity;

import com.yougc.enums.MediaType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Une version d'un fichier de projet. Immuable : on dépose une nouvelle version, on ne remplace jamais. */
@Entity
@Table(name = "project_file_versions")
@SQLRestriction("deleted_at is null")
public class ProjectFileVersion extends BaseEntity {

    @Column(name = "file_id", nullable = false, updatable = false)
    private UUID fileId;

    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Column(name = "mime_type", nullable = false, updatable = false)
    private String mimeType;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false, updatable = false)
    private MediaType mediaType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "note", updatable = false)
    private String note;

    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private UUID uploadedBy;

    protected ProjectFileVersion() {
        // JPA
    }

    public ProjectFileVersion(UUID fileId, int versionNumber, String storageKey, String mimeType, MediaType mediaType,
                              long sizeBytes, String note, UUID uploadedBy) {
        this.fileId = fileId;
        this.versionNumber = versionNumber;
        this.storageKey = storageKey;
        this.mimeType = mimeType;
        this.mediaType = mediaType;
        this.sizeBytes = sizeBytes;
        this.note = note;
        this.uploadedBy = uploadedBy;
    }

    public UUID getFileId() {
        return fileId;
    }

    public int getVersionNumber() {
        return versionNumber;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public String getMimeType() {
        return mimeType;
    }

    public MediaType getMediaType() {
        return mediaType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getNote() {
        return note;
    }

    public UUID getUploadedBy() {
        return uploadedBy;
    }
}
