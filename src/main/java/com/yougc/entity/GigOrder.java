package com.yougc.entity;

import com.yougc.util.Currencies;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

/** Commande d'une formule : photographie du prix et du délai au moment de la commande, lien vers la réservation. */
@Entity
@Table(name = "gig_orders")
@SQLRestriction("deleted_at is null")
public class GigOrder extends BaseEntity {

    @Column(name = "gig_id", nullable = false, updatable = false)
    private UUID gigId;

    @Column(name = "package_id", nullable = false, updatable = false)
    private UUID packageId;

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "booking_id")
    private UUID bookingId;

    @Column(name = "price", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal price;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Column(name = "delivery_days", nullable = false, updatable = false)
    private int deliveryDays;

    @Column(name = "requirements", updatable = false)
    private String requirements;

    protected GigOrder() {
        // JPA
    }

    public GigOrder(UUID gigId, UUID packageId, UUID brandId, UUID creatorId, BigDecimal price, int deliveryDays,
                    String requirements) {
        this.gigId = gigId;
        this.packageId = packageId;
        this.brandId = brandId;
        this.creatorId = creatorId;
        this.price = price;
        this.deliveryDays = deliveryDays;
        this.requirements = requirements;
    }

    public void linkBooking(UUID bookingId) {
        this.bookingId = bookingId;
    }

    public UUID getGigId() {
        return gigId;
    }

    public UUID getPackageId() {
        return packageId;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public int getDeliveryDays() {
        return deliveryDays;
    }

    public String getRequirements() {
        return requirements;
    }
}
