package com.yougc.entity;

import com.yougc.enums.DisputeStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Litige sur un booking : fonds gelés jusqu'à la décision de l'administrateur. */
@Entity
@Table(name = "disputes")
@SQLRestriction("deleted_at is null")
public class Dispute extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "opened_by", nullable = false, updatable = false)
    private UUID openedBy;

    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private DisputeStatus status = DisputeStatus.OPEN;

    @Column(name = "resolution")
    private String resolution;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected Dispute() {
        // JPA
    }

    public Dispute(UUID bookingId, UUID openedBy, String reason) {
        this.bookingId = bookingId;
        this.openedBy = openedBy;
        this.reason = reason;
    }

    /** Appelé uniquement par {@code DisputeStateMachine}. */
    public void applyStatus(DisputeStatus status) {
        this.status = status;
    }

    public void recordResolution(String resolution, UUID admin, Instant at) {
        this.resolution = resolution;
        this.resolvedBy = admin;
        this.resolvedAt = at;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getOpenedBy() {
        return openedBy;
    }

    public String getReason() {
        return reason;
    }

    public DisputeStatus getStatus() {
        return status;
    }

    public String getResolution() {
        return resolution;
    }

    public UUID getResolvedBy() {
        return resolvedBy;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }
}
