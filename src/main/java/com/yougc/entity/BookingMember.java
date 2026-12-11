package com.yougc.entity;

import com.yougc.enums.CreativeRole;
import com.yougc.enums.MemberInviteStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Un créateur invité sur un booking (INVITED → ACCEPTED / DECLINED / EXPIRED). */
@Entity
@Table(name = "booking_members")
@SQLRestriction("deleted_at is null")
public class BookingMember extends VersionedEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, updatable = false)
    private CreativeRole role;

    @Column(name = "rate", nullable = false, precision = 12, scale = 3)
    private BigDecimal rate;

    @Enumerated(EnumType.STRING)
    @Column(name = "invite_status", nullable = false)
    private MemberInviteStatus inviteStatus = MemberInviteStatus.INVITED;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "replaced_by_member_id")
    private UUID replacedByMemberId;

    protected BookingMember() {
        // JPA
    }

    public BookingMember(UUID bookingId, UUID creatorId, CreativeRole role, BigDecimal rate, Instant expiresAt) {
        this.bookingId = bookingId;
        this.creatorId = creatorId;
        this.role = role;
        this.rate = rate;
        this.expiresAt = expiresAt;
    }

    public boolean isActive() {
        return inviteStatus == MemberInviteStatus.INVITED || inviteStatus == MemberInviteStatus.ACCEPTED;
    }

    public boolean isExpiredAt(Instant now) {
        return inviteStatus == MemberInviteStatus.INVITED && expiresAt != null && !expiresAt.isAfter(now);
    }

    /** Appelé uniquement par {@code BookingMemberStateMachine}. */
    public void applyInviteStatus(MemberInviteStatus status, Instant now) {
        this.inviteStatus = status;
        this.respondedAt = now;
    }

    public void markReplacedBy(UUID memberId) {
        this.replacedByMemberId = memberId;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public CreativeRole getRole() {
        return role;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public MemberInviteStatus getInviteStatus() {
        return inviteStatus;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public UUID getReplacedByMemberId() {
        return replacedByMemberId;
    }
}
