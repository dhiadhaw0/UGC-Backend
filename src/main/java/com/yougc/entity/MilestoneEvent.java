package com.yougc.entity;

import com.yougc.enums.MilestoneEventKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Une ligne du fil de validation d'un jalon. Jamais modifiée après coup. */
@Entity
@Table(name = "milestone_events")
@SQLRestriction("deleted_at is null")
public class MilestoneEvent extends BaseEntity {

    @Column(name = "milestone_id", nullable = false, updatable = false)
    private UUID milestoneId;

    @Column(name = "author_user_id", nullable = false, updatable = false)
    private UUID authorUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private MilestoneEventKind kind;

    @Column(name = "message", updatable = false)
    private String message;

    protected MilestoneEvent() {
        // JPA
    }

    public MilestoneEvent(UUID milestoneId, UUID authorUserId, MilestoneEventKind kind, String message) {
        this.milestoneId = milestoneId;
        this.authorUserId = authorUserId;
        this.kind = kind;
        this.message = message;
    }

    public UUID getMilestoneId() {
        return milestoneId;
    }

    public UUID getAuthorUserId() {
        return authorUserId;
    }

    public MilestoneEventKind getKind() {
        return kind;
    }

    public String getMessage() {
        return message;
    }
}
