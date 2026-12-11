package com.yougc.entity;

import com.yougc.enums.RefundStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "refunds")
@SQLRestriction("deleted_at is null")
public class Refund extends BaseEntity {

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 12, scale = 3)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "reason", updatable = false)
    private String reason;

    @Column(name = "stripe_refund_id")
    private String stripeRefundId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private RefundStatus status;

    @Column(name = "requested_by", updatable = false)
    private UUID requestedBy;

    protected Refund() {
        // JPA
    }

    public Refund(UUID paymentId, BigDecimal amount, String currency, String reason, String stripeRefundId,
                  RefundStatus status, UUID requestedBy) {
        this.paymentId = paymentId;
        this.amount = amount;
        this.currency = currency;
        this.reason = reason;
        this.stripeRefundId = stripeRefundId;
        this.status = status;
        this.requestedBy = requestedBy;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getReason() {
        return reason;
    }

    public String getStripeRefundId() {
        return stripeRefundId;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }
}
