package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/**
 * Part d'un membre d'agence dans une réservation, figée à la création du membre de réservation : modifier l'agence
 * ensuite (départ, nouveaux pourcentages) ne change jamais qui est payé ni combien pour une réservation déjà faite.
 */
@Entity
@Table(name = "booking_member_payout_shares")
@SQLRestriction("deleted_at is null")
public class BookingMemberPayoutShare extends BaseEntity {

    @Column(name = "booking_member_id", nullable = false, updatable = false)
    private UUID bookingMemberId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "share_bps", nullable = false, updatable = false)
    private int shareBps;

    protected BookingMemberPayoutShare() {
        // JPA
    }

    public BookingMemberPayoutShare(UUID bookingMemberId, UUID creatorId, int shareBps) {
        this.bookingMemberId = bookingMemberId;
        this.creatorId = creatorId;
        this.shareBps = shareBps;
    }

    public UUID getBookingMemberId() {
        return bookingMemberId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public int getShareBps() {
        return shareBps;
    }
}
