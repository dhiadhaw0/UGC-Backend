package com.yougc.entity;

import com.yougc.enums.SupportCategory;
import com.yougc.enums.SupportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Ticket de support : un sujet, un demandeur, éventuellement une réservation (obligatoire pour une médiation). */
@Entity
@Table(name = "support_tickets")
@SQLRestriction("deleted_at is null")
public class SupportTicket extends BaseEntity {

    @Column(name = "requester_id", nullable = false, updatable = false)
    private UUID requesterId;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, updatable = false, length = 12)
    private SupportCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private SupportStatus status = SupportStatus.OPEN;

    @Column(name = "subject", nullable = false, updatable = false)
    private String subject;

    @Column(name = "booking_id", updatable = false)
    private UUID bookingId;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    @Column(name = "last_staff_reply_at")
    private Instant lastStaffReplyAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected SupportTicket() {
        // JPA
    }

    public SupportTicket(UUID requesterId, SupportCategory category, String subject, UUID bookingId, Instant now) {
        this.requesterId = requesterId;
        this.category = category;
        this.subject = subject;
        this.bookingId = bookingId;
        this.lastMessageAt = now;
    }

    /** Un message de l'utilisateur redonne la parole à l'équipe ; une réponse de l'équipe la rend à l'utilisateur. */
    public void onMessage(boolean staff, Instant now) {
        this.lastMessageAt = now;
        if (staff) {
            this.lastStaffReplyAt = now;
            this.status = SupportStatus.ANSWERED;
        } else {
            this.status = SupportStatus.OPEN;
        }
    }

    public void close(Instant now) {
        this.status = SupportStatus.CLOSED;
        this.closedAt = now;
    }

    public void reopen(Instant now) {
        this.status = SupportStatus.OPEN;
        this.closedAt = null;
        this.lastMessageAt = now;
    }

    public UUID getRequesterId() {
        return requesterId;
    }

    public SupportCategory getCategory() {
        return category;
    }

    public SupportStatus getStatus() {
        return status;
    }

    public String getSubject() {
        return subject;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public Instant getLastMessageAt() {
        return lastMessageAt;
    }

    public Instant getLastStaffReplyAt() {
        return lastStaffReplyAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }
}
