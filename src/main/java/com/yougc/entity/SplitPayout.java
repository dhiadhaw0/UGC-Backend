package com.yougc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.util.UUID;

/** Ce qu'un membre d'agence a reçu quand une part partagée a été libérée (montant brut, commission, transfert Stripe). */
@Entity
@Table(name = "split_payouts")
@SQLRestriction("deleted_at is null")
public class SplitPayout extends BaseEntity {

    @Column(name = "payment_split_id", nullable = false, updatable = false)
    private UUID paymentSplitId;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "gross", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal gross;

    @Column(name = "withholding_amount", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal withholdingAmount = BigDecimal.ZERO;

    @Column(name = "platform_fee", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal platformFee;

    @Column(name = "stripe_transfer_id", updatable = false)
    private String stripeTransferId;

    protected SplitPayout() {
        // JPA
    }

    public SplitPayout(UUID paymentSplitId, UUID creatorId, BigDecimal gross, BigDecimal platformFee,
                       BigDecimal withholdingAmount, String stripeTransferId) {
        this.paymentSplitId = paymentSplitId;
        this.creatorId = creatorId;
        this.gross = gross;
        this.platformFee = platformFee;
        this.withholdingAmount = withholdingAmount;
        this.stripeTransferId = stripeTransferId;
    }

    public UUID getPaymentSplitId() {
        return paymentSplitId;
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public BigDecimal getGross() {
        return gross;
    }

    public BigDecimal getPlatformFee() {
        return platformFee;
    }

    public BigDecimal getWithholdingAmount() {
        return withholdingAmount;
    }

    public BigDecimal getNet() {
        return gross.subtract(platformFee).subtract(withholdingAmount);
    }

    public String getStripeTransferId() {
        return stripeTransferId;
    }
}
