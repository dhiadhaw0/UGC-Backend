package com.yougc.entity;

import com.yougc.enums.PaymentProvider;
import com.yougc.enums.PaymentStatus;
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

/** Paiement d'un booking : fonds de la marque conservés en séquestre puis libérés par créateur. Verrou optimiste. */
@Entity
@Table(name = "payments")
@SQLRestriction("deleted_at is null")
public class Payment extends VersionedEntity {

    /** Booking payé ; null pour le dépôt d'une campagne UGC (exactement un des deux est renseigné). */
    @Column(name = "booking_id", updatable = false)
    private UUID bookingId;

    @Column(name = "ugc_campaign_id", updatable = false)
    private UUID ugcCampaignId;

    /** Pourboire ou bonus payé ; null pour une réservation ou une campagne (exactement une des trois cibles). */
    @Column(name = "gratuity_id", updatable = false)
    private UUID gratuityId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    /** Taux de commission (%) gelé à la création du paiement ; {@code null} = paiement antérieur (réglage courant). */
    @Column(name = "fee_percent", updatable = false, precision = 6, scale = 3)
    private BigDecimal feePercent;

    @Column(name = "brand_id", nullable = false, updatable = false)
    private UUID brandId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal amount;

    @Column(name = "platform_fee", nullable = false, precision = 12, scale = 3)
    private BigDecimal platformFee;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency = Currencies.PLATFORM;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PaymentStatus status = PaymentStatus.PENDING;

    /** Passerelle qui a encaissé : annulation et remboursement repartent toujours par elle. */
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false)
    private PaymentProvider provider = PaymentProvider.STRIPE;

    /** Référence du paiement chez la passerelle (colonne historique, nommée d'après Stripe). */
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

    /** Dépôt unique d'une marque pour une campagne UGC : un escrow par créateur de campagne accepté. */
    public static Payment forCampaign(UUID ugcCampaignId, UUID brandId, BigDecimal amount, BigDecimal platformFee,
                                      String currency) {
        Payment p = new Payment(null, brandId, amount, platformFee, currency);
        p.ugcCampaignId = ugcCampaignId;
        return p;
    }

    /** Pourboire ou bonus : paiement distinct, libéré aussitôt au créateur (pas de séquestre). */
    public static Payment forGratuity(UUID gratuityId, UUID brandId, BigDecimal amount, BigDecimal platformFee, String currency) {
        Payment p = new Payment(null, brandId, amount, platformFee, currency);
        p.gratuityId = gratuityId;
        return p;
    }

    /** Abonnement d'une marque : l'argent va à la plateforme, sans séquestre ni part de créateur. */
    public static Payment forSubscription(UUID subscriptionId, UUID brandId, BigDecimal amount, String currency) {
        Payment p = new Payment(null, brandId, amount, BigDecimal.ZERO, currency);
        p.subscriptionId = subscriptionId;
        return p;
    }

    /** Fige le taux de commission (%) appliqué à ce paiement, à sa création. */
    public Payment withFeePercent(BigDecimal percent) {
        this.feePercent = percent;
        return this;
    }

    public void attachPaymentIntent(PaymentProvider provider, String paymentIntentId) {
        this.provider = provider;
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

    public UUID getUgcCampaignId() {
        return ugcCampaignId;
    }

    public UUID getGratuityId() {
        return gratuityId;
    }

    public UUID getSubscriptionId() {
        return subscriptionId;
    }

    public BigDecimal getFeePercent() {
        return feePercent;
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

    public PaymentProvider getProvider() {
        return provider;
    }

    public String getStripePaymentIntentId() {
        return stripePaymentIntentId;
    }

    public Instant getPaidAt() {
        return paidAt;
    }
}
