package com.yougc.dto;

import com.yougc.enums.PaymentStatus;
import com.yougc.enums.PayoutOnboardingStatus;
import com.yougc.enums.RefundStatus;
import com.yougc.enums.SplitStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO du paiement, de l'escrow et de l'onboarding des créateurs. */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    /** Réponse de POST /bookings/{id}/pay : le client confirme avec Stripe Elements grâce au {@code clientSecret}. */
    public record PayIntentView(UUID paymentId, String paymentIntentId, String clientSecret, BigDecimal amount,
                                String currency, PaymentStatus status) {
    }

    public record SplitView(UUID id, UUID creatorId, UUID bookingMemberId, BigDecimal amount, BigDecimal platformFee,
                            SplitStatus status, Instant releasedAt) {
    }

    public record RefundView(UUID id, BigDecimal amount, String currency, String reason, RefundStatus status,
                             Instant createdAt) {
    }

    /** Un créateur ne reçoit que SA part ; la marque et l'admin voient tout. */
    public record PaymentView(UUID id, UUID bookingId, BigDecimal amount, BigDecimal platformFee, String currency,
                              PaymentStatus status, Instant paidAt, BigDecimal escrowBalance, List<SplitView> splits,
                              List<RefundView> refunds) {
    }

    /** POST /bookings/{id}/refund : sans montant = remboursement de tout ce qui reste en séquestre. */
    public record RefundRequest(
            @DecimalMin(value = "0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
            @Size(max = 500) String reason) {
    }

    public record PayoutAccountView(PayoutOnboardingStatus onboardingStatus, boolean chargesEnabled,
                                    boolean payoutsEnabled, boolean detailsSubmitted) {
    }

    /** POST /creators/me/payout-account : lien d'onboarding Stripe (à ouvrir dans le navigateur). */
    public record OnboardingLinkView(String url, Instant expiresAt, PayoutAccountView account) {
    }

    /** Ce qu'un module doit savoir d'un booking pour le payer (voir BookingService.paymentInfo). */
    public record BookingPaymentInfo(UUID bookingId, UUID brandId, BigDecimal totalCost, BigDecimal platformFee,
                                     String currency, com.yougc.enums.BookingStatus status, boolean readyToPay) {
    }

    /** Part d'un membre accepté (devient un {@code payment_split}). */
    public record MemberShare(UUID memberId, UUID creatorId, BigDecimal rate) {
    }
}
