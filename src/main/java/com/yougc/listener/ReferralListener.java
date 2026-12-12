package com.yougc.listener;

import com.yougc.event.PaymentEvents.PaymentEscrowedEvent;
import com.yougc.event.UgcEvents.CampaignFundedEvent;
import com.yougc.repository.PaymentRepository;
import com.yougc.service.RewardsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Récompense un parrainage une fois le premier paiement d'une marque VALIDÉ en séquestre (après commit) : une récompense
 * qui échoue ne remet jamais en cause un paiement. Seuls les paiements de réservation et de campagne comptent (ni les
 * abonnements ni les pourboires).
 */
@Component
public class ReferralListener {

    private static final Logger log = LoggerFactory.getLogger(ReferralListener.class);

    private final RewardsService rewards;
    private final PaymentRepository payments;

    public ReferralListener(RewardsService rewards, PaymentRepository payments) {
        this.rewards = rewards;
        this.payments = payments;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBookingFunded(PaymentEscrowedEvent event) {
        reward(event.paymentId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCampaignFunded(CampaignFundedEvent event) {
        reward(event.paymentId());
    }

    private void reward(UUID paymentId) {
        try {
            payments.findById(paymentId).ifPresent(p -> rewards.onBrandPaid(p.getBrandId()));
        } catch (RuntimeException e) {
            log.warn("Could not reward the referral of payment {}: {}", paymentId, e.toString());
        }
    }
}
