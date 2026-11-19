package com.yougc.entity;

import com.yougc.enums.DeliveryStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Livraison d'un créateur pour un booking : DRAFT/FINAL/RAW soumis, relus par la marque (révisions plafonnées). */
@Entity
@Table(name = "deliveries")
@SQLRestriction("deleted_at is null")
public class Delivery extends VersionedEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private DeliveryStatus status = DeliveryStatus.PENDING;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_comment")
    private String reviewComment;

    @Column(name = "revision_count", nullable = false)
    private int revisionCount;

    /** Plus petit nombre d'heures avant l'échéance pour lequel un rappel a déjà été envoyé. */
    @Column(name = "last_reminder_hours")
    private Integer lastReminderHours;

    protected Delivery() {
        // JPA
    }

    public Delivery(UUID bookingId, UUID creatorId) {
        this.bookingId = bookingId;
        this.creatorId = creatorId;
    }

    /** Appelé uniquement par {@code DeliveryStateMachine}. */
    public void applyStatus(DeliveryStatus status) {
        this.status = status;
    }

    public void recordSubmission(Instant at) {
        this.submittedAt = at;
    }

    public void recordReview(Instant at, String comment) {
        this.reviewedAt = at;
        this.reviewComment = comment;
    }

    public void incrementRevisions() {
        this.revisionCount++;
    }

    public void recordReminder(int hoursBefore) {
        this.lastReminderHours = hoursBefore;
    }

    public Integer getLastReminderHours() {
        return lastReminderHours;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public int getRevisionCount() {
        return revisionCount;
    }
}
