package com.yougc.entity;

import com.yougc.enums.PayoutOnboardingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/** Compte Stripe Connect (Express) d'un créateur : sans {@code payouts_enabled}, il ne peut pas être payé. */
@Entity
@Table(name = "creator_payout_accounts")
@SQLRestriction("deleted_at is null")
public class CreatorPayoutAccount extends BaseEntity {

    @Column(name = "creator_id", nullable = false, updatable = false)
    private UUID creatorId;

    @Column(name = "stripe_account_id")
    private String stripeAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "onboarding_status", nullable = false)
    private PayoutOnboardingStatus onboardingStatus = PayoutOnboardingStatus.NOT_STARTED;

    @Column(name = "charges_enabled", nullable = false)
    private boolean chargesEnabled;

    @Column(name = "payouts_enabled", nullable = false)
    private boolean payoutsEnabled;

    @Column(name = "details_submitted", nullable = false)
    private boolean detailsSubmitted;

    protected CreatorPayoutAccount() {
        // JPA
    }

    public CreatorPayoutAccount(UUID creatorId, String stripeAccountId) {
        this.creatorId = creatorId;
        this.stripeAccountId = stripeAccountId;
        this.onboardingStatus = PayoutOnboardingStatus.PENDING;
    }

    /** Synchronise l'état depuis Stripe (webhook account.updated ou lecture du compte). */
    public void sync(boolean chargesEnabled, boolean payoutsEnabled, boolean detailsSubmitted, boolean restricted) {
        this.chargesEnabled = chargesEnabled;
        this.payoutsEnabled = payoutsEnabled;
        this.detailsSubmitted = detailsSubmitted;
        if (restricted) {
            this.onboardingStatus = PayoutOnboardingStatus.RESTRICTED;
        } else if (payoutsEnabled && detailsSubmitted) {
            this.onboardingStatus = PayoutOnboardingStatus.COMPLETE;
        } else {
            this.onboardingStatus = PayoutOnboardingStatus.PENDING;
        }
    }

    public UUID getCreatorId() {
        return creatorId;
    }

    public String getStripeAccountId() {
        return stripeAccountId;
    }

    public PayoutOnboardingStatus getOnboardingStatus() {
        return onboardingStatus;
    }

    public boolean isChargesEnabled() {
        return chargesEnabled;
    }

    public boolean isPayoutsEnabled() {
        return payoutsEnabled;
    }

    public boolean isDetailsSubmitted() {
        return detailsSubmitted;
    }
}
