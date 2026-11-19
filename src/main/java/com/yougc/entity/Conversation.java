package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Conversation de groupe d'un booking, ouverte à la confirmation. */
@Entity
@Table(name = "conversations")
@SQLRestriction("deleted_at is null")
public class Conversation extends BaseEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "ugc_campaign_id", updatable = false)
    private UUID ugcCampaignId;

    protected Conversation() {
        // JPA
    }

    public Conversation(UUID bookingId) {
        this.bookingId = bookingId;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getUgcCampaignId() {
        return ugcCampaignId;
    }
}
