package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PaymentDtos.BookingPaymentInfo;
import com.yougc.dto.PaymentDtos.MemberShare;
import com.yougc.dto.PaymentDtos.PayIntentView;
import com.yougc.dto.PaymentDtos.PaymentView;
import com.yougc.dto.PaymentDtos.RefundView;
import com.yougc.dto.PaymentDtos.SplitView;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.LedgerAccount;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.SplitStatus;
import com.yougc.event.PaymentEvents.PaymentEscrowedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.repository.RefundRepository;
import com.yougc.service.PaymentGateway.PaymentSession;
import com.yougc.util.Cents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Paiement d'un booking (M10) : création du PaymentIntent après l'acceptation de tous les membres, puis mise en
 * séquestre à la réception du webhook {@code payment_intent.succeeded}.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final PaymentSplitRepository splits;
    private final RefundRepository refunds;
    private final BookingService bookings;
    private final CreatorProfileService creatorProfiles;
    private final PaymentGateways gateways;
    private final LedgerService ledger;
    private final PaymentStateMachine machine;
    private final IdempotencyService idempotency;
    private final EscrowService escrow;
    private final CampaignPaymentService campaignPayments;
    private final GratuityService gratuities;
    private final SubscriptionService subscriptions;
    private final ApplicationEventPublisher events;
    private final CommissionService commission;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, PaymentSplitRepository splits, RefundRepository refunds,
                          BookingService bookings, CreatorProfileService creatorProfiles, PaymentGateways gateways,
                          LedgerService ledger, PaymentStateMachine machine, IdempotencyService idempotency,
                          EscrowService escrow, CampaignPaymentService campaignPayments, GratuityService gratuities,
                          ApplicationEventPublisher events, Clock clock, CommissionService commission,
                          SubscriptionService subscriptions) {
        this.commission = commission;
        this.subscriptions = subscriptions;
        this.payments = payments;
        this.splits = splits;
        this.refunds = refunds;
        this.bookings = bookings;
        this.creatorProfiles = creatorProfiles;
        this.gateways = gateways;
        this.ledger = ledger;
        this.machine = machine;
        this.idempotency = idempotency;
        this.escrow = escrow;
        this.campaignPayments = campaignPayments;
        this.gratuities = gratuities;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ POST /bookings/{id}/pay

    /**
     * Crée (ou retrouve) le PaymentIntent du booking et renvoie le {@code client_secret}. Idempotent : la clé
     * {@code Idempotency-Key} est obligatoire, et un booking n'a jamais deux PaymentIntent actifs.
     */
    @Transactional
    public PayIntentView startPayment(Actor actor, UUID bookingId, String idempotencyKey) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand pays a booking");
        }
        return idempotency.execute(actor.userId(), "payment.pay", idempotencyKey,
                IdempotencyService.hashOf(bookingId), PayIntentView.class, () -> doStart(actor, bookingId));
    }

    private PayIntentView doStart(Actor actor, UUID bookingId) {
        // Le booking est verrouillé : deux requêtes de paiement simultanées (même avec des clés différentes) ne peuvent
        // pas créer deux paiements ; la seconde attend, puis retrouve celui de la première.
        BookingPaymentInfo info = bookings.paymentInfoForUpdate(actor, bookingId);
        Payment existing = payments.findActiveByBookingId(bookingId).orElse(null);
        if (existing != null) {
            if (existing.getStatus() != PaymentStatus.PENDING) {
                throw new ConflictException("PAYMENT_ALREADY_PROCESSED", "This booking is already paid (" + existing.getStatus() + ")");
            }
            PaymentSession pi = gateways.forProvider(existing.getProvider()).retrievePayment(existing.getStripePaymentIntentId());
            return payIntentView(existing, pi);
        }
        if (!info.readyToPay()) {
            throw new ConflictException("BOOKING_NOT_READY_FOR_PAYMENT",
                    "Every member must accept (and the booking must be PENDING) before it can be paid");
        }
        // Le taux est lu ici, une fois, et gelé sur le paiement : la libération ne relit jamais le réglage.
        BigDecimal percent = commission.percentFor(info.brandId());
        BigDecimal fee = commission.feeOf(info.totalCost(), info.currency(), percent);
        if (fee.compareTo(info.platformFee()) != 0) {
            bookings.syncPlatformFee(bookingId, fee); // la marque a changé de formule depuis la réservation
        }
        Payment payment = payments.saveAndFlush(new Payment(bookingId, info.brandId(), info.totalCost(),
                fee, info.currency()).withFeePercent(percent));
        PaymentGateway gateway = gateways.active();
        PaymentSession pi = gateway.createPayment(Cents.of(payment.getAmount(), payment.getCurrency()), payment.getCurrency(),
                "booking_" + bookingId,
                Map.of("booking_id", bookingId.toString(), "payment_id", payment.getId().toString()),
                "pay-" + payment.getId());
        payment.attachPaymentIntent(gateway.provider(), pi.id());
        payments.flush();
        return payIntentView(payment, pi);
    }

    private static PayIntentView payIntentView(Payment p, PaymentSession pi) {
        return new PayIntentView(p.getId(), pi.id(), pi.clientSecret(), p.getAmount(), p.getCurrency(), p.getStatus());
    }

    // ------------------------------------------------------------------ webhooks (appelés par StripeWebhookService)

    /**
     * {@code payment_intent.succeeded} : PENDING → ESCROWED, écritures BRAND → ESCROW, une part par créateur, puis
     * confirmation du booking. Rejouer l'événement n'a aucun effet (le paiement n'est plus PENDING).
     */
    @Transactional
    public void onPaymentSucceeded(String paymentIntentId, long amountReceivedCents) {
        UUID knownId = payments.findIdByStripePaymentIntentId(paymentIntentId).orElse(null);
        if (knownId == null) {
            log.warn("payment_intent.succeeded for an unknown PaymentIntent {}", paymentIntentId);
            return;
        }
        final Payment payment = payments.findByIdForUpdate(knownId).orElseThrow();
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.info("Ignoring payment_intent.succeeded for payment {} already in status {}", payment.getId(), payment.getStatus());
            return;
        }
        if (Cents.of(payment.getAmount(), payment.getCurrency()) != amountReceivedCents) {
            // Ne jamais mettre en séquestre un montant différent de celui attendu : on échoue pour que Stripe réessaie
            // et que l'équipe soit alertée (erreur 5xx journalisée).
            throw new IllegalStateException("Amount mismatch for payment " + payment.getId() + ": expected "
                    + Cents.of(payment.getAmount(), payment.getCurrency()) + " minor units, received " + amountReceivedCents);
        }
        machine.transition(payment, PaymentStatus.ESCROWED);
        payment.markPaid(clock.instant());
        ledger.move(payment, LedgerAccount.BRAND, LedgerAccount.ESCROW, payment.getAmount(), "Payment received");

        if (payment.getUgcCampaignId() != null) {
            campaignPayments.onFunded(payment); // dépôt d'une campagne UGC : une part par créateur de campagne
            return;
        }
        if (payment.getGratuityId() != null) {
            gratuities.onFunded(payment); // pourboire / bonus : une part, libérée aussitôt
            return;
        }
        if (payment.getSubscriptionId() != null) {
            subscriptions.onFunded(payment); // abonnement de la marque : période activée, argent à la plateforme
            return;
        }

        List<MemberShare> shares = bookings.acceptedShares(payment.getBookingId());
        splits.saveAll(shares.stream()
                .map(s -> new PaymentSplit(payment.getId(), s.creatorId(), s.memberId(), s.rate())).toList());
        BigDecimal sum = shares.stream().map(MemberShare::rate).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(payment.getAmount()) != 0) {
            throw new IllegalStateException("Splits (" + sum + ") do not add up to the payment " + payment.getAmount());
        }
        payments.flush();
        ledger.assertBalanced(payment.getId());

        if (bookings.statusOf(payment.getBookingId()) == BookingStatus.PENDING) {
            events.publishEvent(new PaymentEscrowedEvent(payment.getBookingId(), payment.getId()));
        } else {
            // Le booking a été annulé entre la création du PaymentIntent et le paiement : on rembourse tout de suite.
            log.warn("Booking {} is no longer PENDING: refunding payment {}", payment.getBookingId(), payment.getId());
            escrow.refundAllBecauseBookingIsNotPayable(payment.getId());
        }
    }

    /** {@code payment_intent.canceled} : le PaymentIntent ne pourra plus aboutir. */
    @Transactional
    public void onPaymentCanceled(String paymentIntentId) {
        payments.findIdByStripePaymentIntentId(paymentIntentId).ifPresent(id -> {
            Payment locked = payments.findByIdForUpdate(id).orElseThrow();
            if (locked.getStatus() == PaymentStatus.PENDING) {
                machine.transition(locked, PaymentStatus.FAILED);
                if (locked.getGratuityId() != null) {
                    gratuities.onFailed(locked);
                }
                if (locked.getSubscriptionId() != null) {
                    subscriptions.onFailed(locked);
                }
            }
        });
    }

    // ------------------------------------------------------------------ GET /bookings/{id}/payment

    @Transactional(readOnly = true)
    public PaymentView view(Actor actor, UUID bookingId) {
        UUID viewerCreatorId = null;
        if (actor.isCreator()) {
            viewerCreatorId = creatorProfiles.creatorIdOf(actor.userId());
            if (!bookings.isMember(bookingId, viewerCreatorId)) {
                throw new ResourceNotFoundException("booking", bookingId);
            }
        } else {
            bookings.paymentInfo(actor, bookingId); // contrôle d'accès marque / admin
        }
        Payment payment = payments.findActiveByBookingId(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("payment for booking", bookingId));
        List<PaymentSplit> all = splits.findByPaymentIdOrderByCreatedAtAsc(payment.getId());
        BigDecimal escrowBalance = all.stream().filter(s -> s.getStatus() == SplitStatus.PENDING)
                .map(PaymentSplit::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        final UUID creatorFilter = viewerCreatorId;
        List<SplitView> splitViews = all.stream()
                .filter(s -> creatorFilter == null || s.getCreatorId().equals(creatorFilter))
                .map(s -> new SplitView(s.getId(), s.getCreatorId(), s.getBookingMemberId(), s.getAmount(),
                        s.getPlatformFee(), s.getStatus(), s.getReleasedAt())).toList();
        boolean creator = viewerCreatorId != null;
        List<RefundView> refundViews = creator ? List.of() : refunds.findByPaymentIdOrderByCreatedAtAsc(payment.getId()).stream()
                .map(r -> new RefundView(r.getId(), r.getAmount(), r.getCurrency(), r.getReason(), r.getStatus(), r.getCreatedAt()))
                .toList();
        return new PaymentView(payment.getId(), payment.getBookingId(), creator ? null : payment.getAmount(),
                creator ? null : payment.getPlatformFee(), payment.getCurrency(), payment.getStatus(), payment.getPaidAt(),
                creator ? null : escrowBalance, splitViews, refundViews);
    }
}
