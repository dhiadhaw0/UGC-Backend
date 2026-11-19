package com.yougc.entity;

import com.yougc.enums.ShippingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/** Envoi du produit à un créateur de campagne. L'adresse n'est stockée que chiffrée (AES-256-GCM). */
@Entity
@Table(name = "ugc_shipping")
@SQLRestriction("deleted_at is null")
public class UgcShipping extends VersionedEntity {

    @Column(name = "campaign_creator_id", nullable = false, updatable = false)
    private UUID campaignCreatorId;

    @Column(name = "address")
    private String address;

    @Column(name = "carrier")
    private String carrier;

    @Column(name = "tracking_number")
    private String trackingNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ShippingStatus status = ShippingStatus.TO_SHIP;

    @Column(name = "shipped_at")
    private Instant shippedAt;

    @Column(name = "received_at")
    private Instant receivedAt;

    protected UgcShipping() {
        // JPA
    }

    public UgcShipping(UUID campaignCreatorId) {
        this.campaignCreatorId = campaignCreatorId;
    }

    public void changeEncryptedAddress(String encryptedAddress) {
        this.address = encryptedAddress;
    }

    public void ship(String carrier, String trackingNumber, Instant at) {
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
        this.shippedAt = at;
    }

    public void markReceived(Instant at) {
        this.receivedAt = at;
    }

    /** Appelé uniquement par {@code ShippingStateMachine}. */
    public void applyStatus(ShippingStatus status) {
        this.status = status;
    }

    public UUID getCampaignCreatorId() {
        return campaignCreatorId;
    }

    /** Adresse chiffrée (Base64) : ne jamais l'exposer telle quelle. */
    public String getEncryptedAddress() {
        return address;
    }

    public String getCarrier() {
        return carrier;
    }

    public String getTrackingNumber() {
        return trackingNumber;
    }

    public ShippingStatus getStatus() {
        return status;
    }

    public Instant getShippedAt() {
        return shippedAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
