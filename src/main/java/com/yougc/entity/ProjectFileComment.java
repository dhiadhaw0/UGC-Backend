package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Commentaire sur une version de fichier, avec une position facultative (en millisecondes, pour une vidéo ou un son). */
@Entity
@Table(name = "project_file_comments")
@SQLRestriction("deleted_at is null")
public class ProjectFileComment extends BaseEntity {

    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID versionId;

    @Column(name = "author_user_id", nullable = false, updatable = false)
    private UUID authorUserId;

    @Column(name = "message", nullable = false, updatable = false)
    private String message;

    @Column(name = "timecode_ms", updatable = false)
    private Integer timecodeMs;

    @Column(name = "page_number", updatable = false)
    private Integer pageNumber;

    @Column(name = "pin_x", updatable = false)
    private Integer pinX;

    @Column(name = "pin_y", updatable = false)
    private Integer pinY;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    protected ProjectFileComment() {
        // JPA
    }

    public ProjectFileComment(UUID versionId, UUID authorUserId, String message, Integer timecodeMs, Integer pageNumber,
                              Integer pinX, Integer pinY) {
        this.versionId = versionId;
        this.authorUserId = authorUserId;
        this.message = message;
        this.timecodeMs = timecodeMs;
        this.pageNumber = pageNumber;
        this.pinX = pinX;
        this.pinY = pinY;
    }

    public void resolve(UUID byUser, Instant when) {
        this.resolvedAt = when;
        this.resolvedBy = byUser;
    }

    public void reopen() {
        this.resolvedAt = null;
        this.resolvedBy = null;
    }

    public boolean isResolved() {
        return resolvedAt != null;
    }

    public UUID getVersionId() {
        return versionId;
    }

    public UUID getAuthorUserId() {
        return authorUserId;
    }

    public String getMessage() {
        return message;
    }

    public Integer getTimecodeMs() {
        return timecodeMs;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public Integer getPinX() {
        return pinX;
    }

    public Integer getPinY() {
        return pinY;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }
}
