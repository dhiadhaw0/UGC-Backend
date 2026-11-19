package com.yougc.entity;

import com.yougc.enums.PaymentStatus;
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

/** Paiement d'un booking : fonds de la marque conservés en séquestre puis libérés par créateur. Verrou optimiste. */
@Entity
@Table(name = "payments")
@SQLRestriction("deleted_at is null")
public class Payment extends VersionedEntity {

    @Column(name = "booking_id", nullable = false, updatable = false)
    private UUID bookingId;

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "platform_fee", nullable = false, precision = 12, scale = 2)
    private BigDecimal platformFee;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency = "EUR";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PaymentStatus status = PaymentStatus.PENDING;

    @Column(name = "stripe_payment_intent_id")
    private String stripePaymentIntentId;

    @Column(name = "paid_at")
    private Instant paidAt;

    protected Payment() {
        // JPA
    }

    public Payment(UUID bookingId, UUID brandId, BigDecimal amount, BigDecimal platformFee, String currency) {
        this.bookingId = bookingId;
        this.brandId = brandId;
        this.amount = amount;
        this.platformFee = platformFee;
        this.currency = currency;
    }

    public void attachPaymentIntent(String paymentIntentId) {
        this.stripePaymentIntentId = paymentIntentId;
    }

    public void markPaid(Instant at) {
        this.paidAt = at;
    }

    /** Appelé uniquement par {@code PaymentStateMachine}. */
    public void applyStatus(PaymentStatus status) {
        this.status = status;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    public UUID getBrandId() {
        return brandId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getPlatformFee() {
        return platformFee;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getStripePaymentIntentId() {
        return stripePaymentIntentId;
    }

    public Instant getPaidAt() {
        return paidAt;
    }
}
