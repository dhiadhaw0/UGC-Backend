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

    /** null pour la conversation d'une campagne UGC (exactement un des deux parents, contrainte en base). */
    @Column(name = "booking_id", updatable = false)
    private UUID bookingId;

    @Column(name = "ugc_campaign_id", updatable = false)
    private UUID ugcCampaignId;

    protected Conversation() {
        // JPA
    }

    public Conversation(UUID bookingId) {
        this.bookingId = bookingId;
    }

    public static Conversation forCampaign(UUID ugcCampaignId) {
        Conversation c = new Conversation();
        c.ugcCampaignId = ugcCampaignId;
        return c;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getUgcCampaignId() {
        return ugcCampaignId;
    }
}
