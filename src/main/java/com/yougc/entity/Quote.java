package com.yougc.entity;

import com.yougc.enums.QuoteStatus;
import com.yougc.util.Currencies;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Devis : la marque décrit un besoin à un créateur, le créateur répond par une offre (prix, délai, validité). */
@Entity
@Table(name = "quotes")
@SQLRestriction("deleted_at is null")
public class Quote extends VersionedEntity {

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "title", nullable = false, updatable = false)
    private String title;

    @Column(name = "description", nullable = false, updatable = false)
    private String description;

    @Column(name = "budget_hint", precision = 12, scale = 3, updatable = false)
    private BigDecimal budgetHint;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private QuoteStatus status = QuoteStatus.REQUESTED;

    @Column(name = "price", precision = 12, scale = 3)
    private BigDecimal price;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "delivery_days")
    private Integer deliveryDays;

    @Column(name = "offer_message")
    private String offerMessage;

    @Column(name = "offer_expires_at")
    private Instant offerExpiresAt;

    @Column(name = "booking_id")
    private UUID bookingId;

    protected Quote() {
        // JPA
    }

    public Quote(UUID brandId, UUID creatorId, String title, String description, BigDecimal budgetHint) {
        this.brandId = brandId;
        this.creatorId = creatorId;
        this.title = title;
        this.description = description;
        this.budgetHint = budgetHint;
    }

    /** Le créateur chiffre (ou rechiffre après discussion) : appelé après la machine à états. */
    public void recordOffer(BigDecimal price, int deliveryDays, String message, Instant expiresAt) {
        this.price = price;
        this.deliveryDays = deliveryDays;
        this.offerMessage = message;
        this.offerExpiresAt = expiresAt;
    }

    /** Appelé uniquement par {@code QuoteStateMachine}. */
    public void applyStatus(QuoteStatus status) {
        this.status = status;
    }

    public void linkBooking(UUID bookingId) {
        this.bookingId = bookingId;
    }

    public boolean offerExpiredAt(Instant now) {
        return status == QuoteStatus.OFFERED && offerExpiresAt != null && !offerExpiresAt.isAfter(now);
    }

    public UUID getBrandId() {
        return brandId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getBudgetHint() {
        return budgetHint;
    }

    public QuoteStatus getStatus() {
        return status;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getDeliveryDays() {
        return deliveryDays;
    }

    public String getOfferMessage() {
        return offerMessage;
    }

    public Instant getOfferExpiresAt() {
        return offerExpiresAt;
    }

    public UUID getBookingId() {
        return bookingId;
    }
}
