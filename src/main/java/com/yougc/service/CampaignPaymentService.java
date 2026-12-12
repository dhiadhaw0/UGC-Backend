package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PaymentDtos.PayIntentView;
import com.yougc.dto.PaymentDtos.RefundView;
import com.yougc.dto.UgcDtos.CampaignPaymentView;
import com.yougc.dto.UgcDtos.CampaignSplitView;
import com.yougc.entity.CampaignCreator;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.CreatorCampaignStatus;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.SplitStatus;
import com.yougc.event.UgcEvents.CampaignCreatorRemovedEvent;
import com.yougc.event.UgcEvents.CampaignFundedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.CampaignCreatorRepository;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.service.PaymentGateway.PaymentSession;
import com.yougc.util.Cents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dépôt unique d'une marque pour une campagne UGC : un PaymentIntent couvre la somme des prix des créateurs qui ont
 * accepté ; à la réception du webhook, chaque créateur obtient sa propre part en séquestre (un escrow par
 * {@code campaign_creators}), libérée à l'approbation de son contenu FINAL.
 */
@Service
public class CampaignPaymentService {

    private static final Logger log = LoggerFactory.getLogger(CampaignPaymentService.class);

    private final PaymentRepository payments;
    private final PaymentSplitRepository splits;
    private final CampaignCreatorRepository campaignCreators;
    private final UgcCampaignService campaigns;
    private final PaymentGateways gateways;
    private final LedgerService ledger;
    private final EscrowService escrow;
    private final IdempotencyService idempotency;
    private final PlatformSettingsService settings;
    private final BrandProfileService brands;
    private final CampaignCreatorStateMachine creatorMachine;
    private final CampaignDisputeService campaignDisputes;
    private final ApplicationEventPublisher events;
    private final CommissionService commission;

    public CampaignPaymentService(PaymentRepository payments, PaymentSplitRepository splits, CampaignCreatorRepository campaignCreators,
                                  UgcCampaignService campaigns, PaymentGateways gateways,
                                  LedgerService ledger, EscrowService escrow, IdempotencyService idempotency,
                                  PlatformSettingsService settings, BrandProfileService brands, CampaignCreatorStateMachine creatorMachine,
                                  CampaignDisputeService campaignDisputes, ApplicationEventPublisher events,
                                  CommissionService commission) {
        this.commission = commission;
        this.payments = payments;
        this.splits = splits;
        this.campaignCreators = campaignCreators;
        this.campaigns = campaigns;
        this.gateways = gateways;
        this.ledger = ledger;
        this.escrow = escrow;
        this.idempotency = idempotency;
        this.settings = settings;
        this.brands = brands;
        this.creatorMachine = creatorMachine;
        this.campaignDisputes = campaignDisputes;
        this.events = events;
    }

    // ------------------------------------------------------------------ POST /ugc/campaigns/{id}/pay

    /**
     * Crée (ou retrouve) le PaymentIntent du dépôt. Les offres encore sans réponse sont retirées : l'équipe est figée
     * au montant payé. Idempotent ({@code Idempotency-Key} obligatoire).
     */
    @Transactional
    public PayIntentView startPayment(Actor actor, UUID campaignId, String idempotencyKey) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand funds a campaign");
        }
        return idempotency.execute(actor.userId(), "ugc.pay", idempotencyKey, IdempotencyService.hashOf(campaignId),
                PayIntentView.class, () -> doStart(actor, campaignId));
    }

    private PayIntentView doStart(Actor actor, UUID campaignId) {
        UgcCampaign campaign = campaigns.lockedBrandCampaign(actor, campaignId);
        Payment existing = payments.findActiveByUgcCampaignId(campaignId).orElse(null);
        if (existing != null) {
            if (existing.getStatus() != PaymentStatus.PENDING) {
                throw new ConflictException("PAYMENT_ALREADY_PROCESSED", "This campaign is already funded (" + existing.getStatus() + ")");
            }
            return payIntentView(existing, gateways.forProvider(existing.getProvider()).retrievePayment(existing.getStripePaymentIntentId()));
        }
        if (campaign.getStatus() != CampaignStatus.MATCHING) {
            throw new ConflictException("CAMPAIGN_NOT_READY_FOR_PAYMENT", "A campaign is funded while it is in MATCHING (it is " + campaign.getStatus() + ")");
        }
        List<CampaignCreator> accepted = campaignCreators.findByCampaignIdAndStatusIn(campaignId, EnumSet.of(CreatorCampaignStatus.ACCEPTED));
        int min = settings.getInt(PlatformSettingsService.Keys.UGC_MIN_CREATORS);
        if (accepted.size() < min) {
            throw new ConflictException("NOT_ENOUGH_CREATORS", "At least " + min + " creators must accept before funding (" + accepted.size() + " so far)");
        }
        campaigns.withdrawOffers(campaignId); // l'équipe est figée : plus personne ne peut accepter
        BigDecimal amount = accepted.stream().map(CampaignCreator::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        UUID brandId = brands.brandIdOf(actor.userId());
        BigDecimal percent = commission.percentFor(brandId);
        BigDecimal fee = commission.feeOf(amount, campaign.getCurrency(), percent);
        Payment payment = payments.saveAndFlush(Payment.forCampaign(campaignId, brandId, amount, fee, campaign.getCurrency())
                .withFeePercent(percent));
        PaymentGateway gateway = gateways.active();
        PaymentSession pi = gateway.createPayment(Cents.of(amount, payment.getCurrency()), payment.getCurrency(), "campaign_" + campaignId,
                Map.of("campaign_id", campaignId.toString(), "payment_id", payment.getId().toString()), "pay-" + payment.getId());
        payment.attachPaymentIntent(gateway.provider(), pi.id());
        payments.flush();
        return payIntentView(payment, pi);
    }

    private static PayIntentView payIntentView(Payment p, PaymentSession pi) {
        return new PayIntentView(p.getId(), pi.id(), pi.clientSecret(), p.getAmount(), p.getCurrency(), p.getStatus());
    }

    // ------------------------------------------------------------------ webhook payment_intent.succeeded

    /**
     * Appelé par {@link PaymentService} une fois le paiement ESCROWED et le grand livre alimenté (BRAND → ESCROW) :
     * une part par créateur qui a accepté, puis activation de la campagne. Le paiement est verrouillé par l'appelant.
     */
    @Transactional
    public void onFunded(Payment payment) {
        UUID campaignId = payment.getUgcCampaignId();
        List<CampaignCreator> accepted = campaignCreators.findByCampaignIdAndStatusIn(campaignId, EnumSet.of(CreatorCampaignStatus.ACCEPTED));
        splits.saveAll(accepted.stream().map(c -> PaymentSplit.forCampaignCreator(payment.getId(), c.getCreatorId(), c.getId(), c.getPrice())).toList());
        BigDecimal sum = accepted.stream().map(CampaignCreator::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(payment.getAmount()) != 0) {
            throw new IllegalStateException("Splits (" + sum + ") do not add up to the payment " + payment.getAmount());
        }
        splits.flush();
        ledger.assertBalanced(payment.getId());
        if (campaigns.campaignById(campaignId).getStatus() == CampaignStatus.MATCHING) {
            events.publishEvent(new CampaignFundedEvent(campaignId, payment.getId()));
        } else {
            // La campagne a été annulée entre la création du PaymentIntent et le paiement : remboursement immédiat.
            log.warn("Campaign {} is no longer MATCHING: refunding payment {}", campaignId, payment.getId());
            escrow.refundAllBecauseBookingIsNotPayable(payment.getId());
        }
    }

    // ------------------------------------------------------------------ retrait d'un créateur après l'activation

    /**
     * Retire un créateur de la campagne et rembourse sa part à la marque (administrateur). Règle : remboursement TOTAL, sans
     * frais, commission de la plateforme comprise. Possible tant que la part est en séquestre (contenu FINAL pas encore
     * approuvé) et sans litige ouvert (le litige se règle par sa propre décision). {@code Idempotency-Key} obligatoire.
     */
    @Transactional
    public RefundView removeCreator(Actor admin, UUID campaignCreatorId, String reason, String idempotencyKey) {
        if (!admin.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only an administrator refunds a creator's share");
        }
        return idempotency.execute(admin.userId(), "ugc.creator.refund", idempotencyKey, IdempotencyService.hashOf(campaignCreatorId, reason),
                RefundView.class, () -> doRemove(admin, campaignCreatorId, reason, idempotencyKey));
    }

    private RefundView doRemove(Actor admin, UUID campaignCreatorId, String reason, String idempotencyKey) {
        UgcCampaignService.Participation p = campaigns.participation(admin, campaignCreatorId, true);
        CampaignCreator cc = p.creator();
        if (p.campaign().getStatus() != CampaignStatus.ACTIVE && p.campaign().getStatus() != CampaignStatus.REVIEWING) {
            throw new ConflictException("CAMPAIGN_NOT_ACTIVE", "A creator is removed from an active campaign (status " + p.campaign().getStatus() + ")");
        }
        if (cc.getStatus() != CreatorCampaignStatus.ACCEPTED) {
            throw new ConflictException("NOTHING_IN_ESCROW", "This creator's share is no longer in escrow (status " + cc.getStatus() + ")");
        }
        if (campaignDisputes.isFrozen(campaignCreatorId)) {
            throw new ConflictException("DISPUTE_OPEN", "A dispute is open on this share: resolve the dispute instead");
        }
        RefundView refund = escrow.refundCampaignCreatorShare(admin.userId(), p.campaign().getId(), cc.getCreatorId(), reason, idempotencyKey);
        creatorMachine.transition(cc, CreatorCampaignStatus.REMOVED);
        campaignCreators.flush();
        campaigns.refreshProgress(p.campaign().getId());
        events.publishEvent(new CampaignCreatorRemovedEvent(p.campaign().getId(), cc.getId(), cc.getCreatorId(), reason));
        return refund;
    }

    // ------------------------------------------------------------------ GET /ugc/campaigns/{id}/payment

    @Transactional(readOnly = true)
    public CampaignPaymentView view(Actor actor, UUID campaignId) {
        campaigns.brandCampaign(actor, campaignId);
        Payment payment = payments.findActiveByUgcCampaignId(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("payment for campaign", campaignId));
        List<PaymentSplit> all = splits.findByPaymentIdOrderByCreatedAtAsc(payment.getId());
        BigDecimal escrowBalance = all.stream().filter(s -> s.getStatus() == SplitStatus.PENDING)
                .map(PaymentSplit::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CampaignPaymentView(payment.getId(), campaignId, payment.getAmount(), payment.getPlatformFee(), payment.getCurrency(),
                payment.getStatus(), payment.getPaidAt(), escrowBalance, all.stream().map(s -> new CampaignSplitView(s.getId(),
                s.getCampaignCreatorId(), s.getCreatorId(), s.getAmount(), s.getPlatformFee(), s.getStatus(), s.getReleasedAt())).toList());
    }
}
