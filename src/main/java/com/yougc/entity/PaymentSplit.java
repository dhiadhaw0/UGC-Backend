package com.yougc.entity;

import com.yougc.enums.SplitStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Part d'un créateur dans un paiement : libérée à l'approbation de ses livrables (commission retenue). */
@Entity
@Table(name = "payment_splits")
@SQLRestriction("deleted_at is null")
public class PaymentSplit extends VersionedEntity {

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    /** Membre de booking ; null pour la part d'un créateur de campagne UGC (exactement un des deux). */
    @Column(name = "booking_member_id", updatable = false)
    private UUID bookingMemberId;

    @Column(name = "campaign_creator_id", updatable = false)
    private UUID campaignCreatorId;

    @Column(name = "amount", nullable = false, precision = 12, scale = 3)
    private BigDecimal amount;

    @Column(name = "platform_fee", nullable = false, precision = 12, scale = 3)
    private BigDecimal platformFee = BigDecimal.ZERO;

    /** Retenue à la source prélevée sur le versement (0 si désactivée ou créateur exonéré), figée à la libération. */
    @Column(name = "withholding_amount", nullable = false, precision = 12, scale = 3)
    private BigDecimal withholdingAmount = BigDecimal.ZERO;

    @Column(name = "withholding_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal withholdingPercent = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private SplitStatus status = SplitStatus.PENDING;

    @Column(name = "stripe_transfer_id")
    private String stripeTransferId;

    @Column(name = "released_at")
    private Instant releasedAt;

    protected PaymentSplit() {
        // JPA
    }

    public PaymentSplit(UUID paymentId, UUID creatorId, UUID bookingMemberId, BigDecimal amount) {
        this.paymentId = paymentId;
        this.creatorId = creatorId;
        this.bookingMemberId = bookingMemberId;
        this.amount = amount;
    }

    public static PaymentSplit forCampaignCreator(UUID paymentId, UUID creatorId, UUID campaignCreatorId, BigDecimal amount) {
        PaymentSplit s = new PaymentSplit(paymentId, creatorId, null, amount);
        s.campaignCreatorId = campaignCreatorId;
        return s;
    }

    /** Montant net versé au créateur (après commission et retenue à la source). */
    public BigDecimal netAmount() {
        return amount.subtract(platformFee).subtract(withholdingAmount);
    }

    public void markReleased(BigDecimal fee, BigDecimal withholding, BigDecimal withholdingPercent, String transferId,
                             Instant at) {
        this.platformFee = fee;
        this.withholdingAmount = withholding;
        this.withholdingPercent = withholdingPercent;
        this.stripeTransferId = transferId;
        this.releasedAt = at;
        this.status = SplitStatus.RELEASED;
    }

    public void markRefunded() {
        this.status = SplitStatus.REFUNDED;
    }

    /** Remboursement partiel : la part encore en séquestre diminue. */
    public void reduceTo(BigDecimal newAmount) {
        this.amount = newAmount;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public UUID getBookingMemberId() {
        return bookingMemberId;
    }

    public UUID getCampaignCreatorId() {
        return campaignCreatorId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getWithholdingAmount() {
        return withholdingAmount;
    }

    public BigDecimal getWithholdingPercent() {
        return withholdingPercent;
    }

    public BigDecimal getPlatformFee() {
        return platformFee;
    }

    public SplitStatus getStatus() {
        return status;
    }

    public String getStripeTransferId() {
        return stripeTransferId;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }
}
