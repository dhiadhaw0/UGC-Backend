package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PaymentDtos.RefundView;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.entity.Refund;
import com.yougc.entity.BookingMemberPayoutShare;
import com.yougc.entity.CreatorPayoutAccount;
import com.yougc.entity.SplitPayout;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.CampaignStatus;
import com.yougc.enums.DisputeDecision;
import com.yougc.enums.LedgerAccount;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.RefundStatus;
import com.yougc.enums.SplitStatus;
import com.yougc.event.PaymentEvents.EscrowReleasedEvent;
import com.yougc.event.PaymentEvents.PaymentRefundedEvent;
import com.yougc.event.UgcEvents.CampaignEscrowReleasedEvent;
import com.yougc.event.UgcEvents.CampaignPaymentRefundedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BookingMemberPayoutShareRepository;
import com.yougc.repository.DisputeRepository;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.repository.RefundRepository;
import com.yougc.repository.SplitPayoutRepository;
import com.yougc.repository.UgcCampaignRepository;
import com.yougc.service.PaymentGateway.RefundData;
import com.yougc.service.PaymentGateway.TransferData;
import com.yougc.util.Cents;
import com.yougc.util.Currencies;
import com.yougc.util.ShareAllocator;
import com.yougc.util.ShareAllocator.Allocation;
import com.yougc.util.ShareAllocator.Share;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Séquestre (escrow) : libération par créateur, remboursements, annulations. C'est le code le plus sensible du
 * projet. Règles :
 * <ul>
 *   <li>toute opération verrouille le paiement (verrou pessimiste) : deux libérations simultanées ne passent pas deux fois ;</li>
 *   <li>toute opération est dans UNE transaction avec ses écritures du grand livre, qui doit rester équilibré ;</li>
 *   <li>chaque appel Stripe porte une clé d'idempotence stable : rejouer après une panne ne crée jamais un 2e transfert ;</li>
 *   <li>l'argent déjà libéré n'est jamais remboursable depuis le séquestre.</li>
 * </ul>
 */
@Service
public class EscrowService {

    private static final Logger log = LoggerFactory.getLogger(EscrowService.class);

    /** Résultat d'une libération ; {@code released=false} quand la part l'était déjà (appel rejoué). */
    public record ReleaseResult(boolean released, UUID splitId, BigDecimal netAmount, BigDecimal platformFee,
                                String transferId, boolean allReleased) {
    }

    private final PaymentRepository payments;
    private final PaymentSplitRepository splits;
    private final RefundRepository refunds;
    private final PayoutAccountService payouts;
    private final PaymentGateways gateways;
    private final WithholdingService withholding;
    private final LedgerService ledger;
    private final PaymentStateMachine machine;
    private final BookingService bookings;
    private final UgcCampaignRepository campaigns;
    private final DisputeRepository disputes;
    private final PlatformSettingsService settings;
    private final IdempotencyService idempotency;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final BookingMemberPayoutShareRepository frozenShares;
    private final SplitPayoutRepository splitPayouts;
    private final WalletService wallets;

    public EscrowService(PaymentRepository payments, PaymentSplitRepository splits, RefundRepository refunds,
                         PayoutAccountService payouts, PaymentGateways gateways, WithholdingService withholding, LedgerService ledger,
                         PaymentStateMachine machine, BookingService bookings, UgcCampaignRepository campaigns, DisputeRepository disputes,
                         PlatformSettingsService settings,
                         IdempotencyService idempotency, AuditService audit, ApplicationEventPublisher events, Clock clock,
                         BookingMemberPayoutShareRepository frozenShares, SplitPayoutRepository splitPayouts, WalletService wallets) {
        this.payments = payments;
        this.splits = splits;
        this.refunds = refunds;
        this.payouts = payouts;
        this.gateways = gateways;
        this.withholding = withholding;
        this.ledger = ledger;
        this.machine = machine;
        this.bookings = bookings;
        this.campaigns = campaigns;
        this.disputes = disputes;
        this.settings = settings;
        this.idempotency = idempotency;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.frozenShares = frozenShares;
        this.splitPayouts = splitPayouts;
        this.wallets = wallets;
    }

    // ------------------------------------------------------------------ libération

    /**
     * Libère la part d'un créateur : transfert Stripe vers son compte connecté (montant − commission), écritures
     * ESCROW → CREATOR et ESCROW → PLATFORM. Appelé à l'approbation de ses livrables (phase 6).
     */
    @Transactional
    public ReleaseResult release(UUID bookingId, UUID creatorId) {
        Payment payment = lockedPaymentOf(bookingId);
        PaymentSplit split = splits.findByPaymentIdAndCreatorId(payment.getId(), creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("payment split of creator", creatorId));
        if (split.getStatus() == SplitStatus.RELEASED) {
            return new ReleaseResult(false, split.getId(), split.netAmount(), split.getPlatformFee(),
                    split.getStripeTransferId(), payment.getStatus() == PaymentStatus.RELEASED);
        }
        if (split.getStatus() == SplitStatus.REFUNDED) {
            throw new ConflictException("SPLIT_REFUNDED", "This share was refunded to the brand");
        }
        if (payment.getStatus() != PaymentStatus.ESCROWED && payment.getStatus() != PaymentStatus.PARTIALLY_RELEASED) {
            throw new ConflictException("PAYMENT_NOT_RELEASABLE", "Funds cannot be released (payment is " + payment.getStatus() + ")");
        }
        BookingStatus bookingStatus = bookings.statusOf(bookingId);
        if (bookingStatus == BookingStatus.CANCELLED || bookingStatus == BookingStatus.DISPUTED) {
            throw new ConflictException("FUNDS_FROZEN", "Funds are frozen while the booking is " + bookingStatus);
        }
        ReleaseResult result = transferSplit(payment, split, "booking_" + bookingId, creatorId);
        events.publishEvent(new EscrowReleasedEvent(bookingId, payment.getId(), creatorId, result.allReleased()));
        return result;
    }

    /**
     * Libère la part d'un créateur de campagne UGC (approbation de son contenu FINAL) : mêmes règles que pour un
     * booking, sur le dépôt unique de la campagne.
     */
    @Transactional
    public ReleaseResult releaseCampaignCreator(UUID campaignId, UUID creatorId) {
        UUID paymentId = payments.findActiveIdByUgcCampaignId(campaignId)
                .orElseThrow(() -> new ConflictException("NO_PAYMENT", "This campaign has no payment"));
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow();
        PaymentSplit split = splits.findByPaymentIdAndCreatorId(payment.getId(), creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("payment split of creator", creatorId));
        if (split.getStatus() == SplitStatus.RELEASED) {
            return new ReleaseResult(false, split.getId(), split.netAmount(), split.getPlatformFee(),
                    split.getStripeTransferId(), payment.getStatus() == PaymentStatus.RELEASED);
        }
        if (split.getStatus() == SplitStatus.REFUNDED) {
            throw new ConflictException("SPLIT_REFUNDED", "This share was refunded to the brand");
        }
        if (payment.getStatus() != PaymentStatus.ESCROWED && payment.getStatus() != PaymentStatus.PARTIALLY_RELEASED) {
            throw new ConflictException("PAYMENT_NOT_RELEASABLE", "Funds cannot be released (payment is " + payment.getStatus() + ")");
        }
        CampaignStatus campaignStatus = campaigns.findById(campaignId).map(c -> c.getStatus()).orElse(CampaignStatus.CANCELLED);
        if (campaignStatus == CampaignStatus.CANCELLED) {
            throw new ConflictException("FUNDS_FROZEN", "Funds are frozen while the campaign is " + campaignStatus);
        }
        if (split.getCampaignCreatorId() != null
                && disputes.existsByCampaignCreatorIdAndStatusIn(split.getCampaignCreatorId(), CampaignDisputeService.OPEN)) {
            throw new ConflictException("FUNDS_FROZEN", "This creator's share is frozen by a dispute");
        }
        ReleaseResult result = transferSplit(payment, split, "campaign_" + campaignId, creatorId);
        events.publishEvent(new CampaignEscrowReleasedEvent(campaignId, payment.getId(), split.getCampaignCreatorId(),
                creatorId, result.allReleased()));
        return result;
    }

    /**
     * Libère aussitôt un pourboire ou un bonus (pas de séquestre à attendre : la prestation est déjà livrée). Le paiement est
     * verrouillé par l'appelant ; la part va au compte Stripe du créateur, ou à son portefeuille s'il l'a choisi ou si son
     * compte n'est pas prêt.
     */
    @Transactional
    public ReleaseResult releaseGratuity(Payment payment, PaymentSplit split) {
        return transferSplit(payment, split, "gratuity_" + payment.getGratuityId(), split.getCreatorId());
    }

    /**
     * Cœur de la libération : transfert Stripe vers le compte connecté (montant − commission), écritures
     * ESCROW → CREATOR et ESCROW → PLATFORM, statuts. Les contrôles d'état sont faits par l'appelant, paiement verrouillé.
     */
    private ReleaseResult transferSplit(Payment payment, PaymentSplit split, String description, UUID creatorId) {
        List<BookingMemberPayoutShare> frozen = split.frozenMemberId() == null
                ? List.of() : frozenShares.findByBookingMemberId(split.frozenMemberId());
        if (!frozen.isEmpty()) {
            return transferSharedSplit(payment, split, description, creatorId, frozen);
        }
        CreatorPayoutAccount account = payouts.accountOf(creatorId).filter(CreatorPayoutAccount::isPayoutsEnabled).orElse(null);
        boolean toWallet = paidIntoWallet(payment, creatorId, account != null);
        if (account == null && !toWallet) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PAYOUT_ACCOUNT_NOT_READY",
                    "The creator has not finished the payout onboarding; funds stay in escrow");
        }

        BigDecimal fee = platformFeeOn(payment, split.getAmount());
        WithholdingService.Result tax = withholding.forCreator(creatorId, split.getAmount(), fee, payment.getCurrency());
        BigDecimal net = split.getAmount().subtract(fee).subtract(tax.amount()); // ce que le créateur reçoit réellement
        String transferId = null;
        if (net.signum() > 0) {
            if (toWallet) {
                wallets.credit(creatorId, split.getId(), net, payment.getCurrency(), description);
            } else {
                TransferData transfer = transferGateway(payment, account).createTransfer(Cents.of(net, payment.getCurrency()), payment.getCurrency(), account.getStripeAccountId(),
                        description,
                        Map.of("payment_id", payment.getId().toString(), "split_id", split.getId().toString(),
                                "creator_id", creatorId.toString()),
                        "release-" + split.getId());
                transferId = transfer.id();
            }
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.CREATOR, net, "Release to creator " + creatorId);
        }
        if (fee.signum() > 0) {
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.PLATFORM, fee, "Platform commission");
        }
        if (tax.amount().signum() > 0) {
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.TAX, tax.amount(), "Withholding tax on creator " + creatorId);
        }
        split.markReleased(fee, tax.amount(), tax.percent(), transferId, clock.instant());
        boolean allReleased = finishRelease(payment);
        return new ReleaseResult(true, split.getId(), net, fee, transferId, allReleased);
    }

    /**
     * Part d'une agence : le montant est réparti entre les membres selon les pourcentages figés à la réservation
     * (reliquat d'arrondi au propriétaire). Chaque membre est payé seul sur son propre compte, avec sa propre commission
     * calculée sur sa part, et son propre transfert Stripe (clé d'idempotence {@code release-<part>-<membre>} : rejouer
     * après une panne ne crée jamais un 2e transfert). Tout est vérifié AVANT le premier transfert : si un membre n'a pas
     * de compte prêt, rien ne part et les fonds restent en séquestre.
     */
    private ReleaseResult transferSharedSplit(Payment payment, PaymentSplit split, String description, UUID ownerId,
                                              List<BookingMemberPayoutShare> frozen) {
        List<Allocation> allocations = ShareAllocator.allocate(split.getAmount(), ownerId,
                frozen.stream().map(f -> new Share(f.getCreatorId(), f.getShareBps())).toList(),
                Currencies.decimals(payment.getCurrency()));
        Map<UUID, CreatorPayoutAccount> accounts = new java.util.HashMap<>(); // absent = payé dans le portefeuille
        for (Allocation a : allocations) {
            CreatorPayoutAccount account = payouts.accountOf(a.creatorId()).filter(CreatorPayoutAccount::isPayoutsEnabled).orElse(null);
            if (paidIntoWallet(payment, a.creatorId(), account != null)) {
                continue;
            }
            if (account == null) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PAYOUT_ACCOUNT_NOT_READY",
                        "A member of the agency has not finished the payout onboarding; funds stay in escrow");
            }
            accounts.put(a.creatorId(), account);
        }
        BigDecimal totalFee = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal percentUsed = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;
        String firstTransferId = null;
        for (Allocation a : allocations) {
            BigDecimal fee = platformFeeOn(payment, a.gross());
            WithholdingService.Result tax = withholding.forCreator(a.creatorId(), a.gross(), fee, payment.getCurrency());
            BigDecimal net = a.gross().subtract(fee).subtract(tax.amount());
            String transferId = null;
            if (net.signum() > 0 && !accounts.containsKey(a.creatorId())) {
                wallets.credit(a.creatorId(), split.getId(), net, payment.getCurrency(), description);
                ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.CREATOR, net, "Release to creator " + a.creatorId());
            } else if (net.signum() > 0) {
                transferId = transferGateway(payment, accounts.get(a.creatorId())).createTransfer(Cents.of(net, payment.getCurrency()), payment.getCurrency(),
                        accounts.get(a.creatorId()).getStripeAccountId(), description,
                        Map.of("payment_id", payment.getId().toString(), "split_id", split.getId().toString(),
                                "creator_id", a.creatorId().toString()),
                        "release-" + split.getId() + "-" + a.creatorId()).id();
                ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.CREATOR, net, "Release to creator " + a.creatorId());
                firstTransferId = firstTransferId == null ? transferId : firstTransferId;
            }
            splitPayouts.save(new SplitPayout(split.getId(), a.creatorId(), a.gross(), fee, tax.amount(), transferId));
            totalFee = totalFee.add(fee);
            totalTax = totalTax.add(tax.amount());
            percentUsed = tax.amount().signum() > 0 ? tax.percent() : percentUsed;
            totalNet = totalNet.add(net);
        }
        if (totalFee.signum() > 0) {
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.PLATFORM, totalFee, "Platform commission");
        }
        if (totalTax.signum() > 0) {
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.TAX, totalTax, "Withholding tax on agency members");
        }
        split.markReleased(totalFee, totalTax, percentUsed, firstTransferId, clock.instant());
        boolean allReleased = finishRelease(payment);
        return new ReleaseResult(true, split.getId(), totalNet, totalFee, firstTransferId, allReleased);
    }

    /** Commission de la plateforme : celle des réservations, ou celle (réglable, 0 par défaut) des pourboires et bonus. */
    private BigDecimal platformFeeOn(Payment payment, BigDecimal amount) {
        // Taux gelé à la création du paiement ; les paiements antérieurs (NULL) relisent le réglage courant.
        BigDecimal percent = payment.getFeePercent();
        if (percent == null) {
            percent = settings.getDecimal(payment.getGratuityId() != null
                    ? PlatformSettingsService.Keys.GRATUITY_COMMISSION_PERCENT : PlatformSettingsService.Keys.PLATFORM_FEE_PERCENT);
        }
        return amount.multiply(percent)
                .divide(BigDecimal.valueOf(100), Currencies.decimals(payment.getCurrency()), RoundingMode.HALF_UP);
    }

    /**
     * La part nette va-t-elle au portefeuille plutôt qu'à un transfert ? Oui si le créateur l'a choisi ; et pour un
     * pourboire ou un bonus (libéré dans le webhook de paiement, qui ne doit jamais échouer) si son compte Stripe n'est
     * pas prêt : l'argent l'attend alors dans son portefeuille.
     */
    private boolean paidIntoWallet(Payment payment, UUID creatorId, boolean hasReadyAccount) {
        return wallets.isWalletMode(creatorId) || (payment.getGratuityId() != null && !hasReadyAccount);
    }

    /** Fin commune d'une libération : état du paiement, équilibre du grand livre. Renvoie « tout est libéré ». */
    private boolean finishRelease(Payment payment) {
        splits.flush();
        boolean allReleased = splits.findByPaymentIdOrderByCreatedAtAsc(payment.getId()).stream()
                .noneMatch(s -> s.getStatus() == SplitStatus.PENDING);
        if (allReleased) {
            machine.transition(payment, PaymentStatus.RELEASED);
        } else if (payment.getStatus() == PaymentStatus.ESCROWED) {
            machine.transition(payment, PaymentStatus.PARTIALLY_RELEASED);
        }
        payments.flush();
        ledger.assertBalanced(payment.getId());
        return allReleased;
    }

    // ------------------------------------------------------------------ remboursement (admin)

    /** Remboursement total (sans montant) ou partiel de ce qui reste en séquestre. Clé d'idempotence obligatoire. */
    @Transactional
    public RefundView refund(Actor actor, UUID bookingId, BigDecimal requested, String reason, String idempotencyKey) {
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only an administrator can refund a payment");
        }
        return idempotency.execute(actor.userId(), "payment.refund", idempotencyKey,
                IdempotencyService.hashOf(bookingId, requested, reason), RefundView.class,
                () -> doRefund(actor, bookingId, requested, reason, idempotencyKey));
    }

    private RefundView doRefund(Actor actor, UUID bookingId, BigDecimal requested, String reason, String idempotencyKey) {
        Payment payment = lockedPaymentOf(bookingId);
        if (payment.getStatus() != PaymentStatus.ESCROWED && payment.getStatus() != PaymentStatus.PARTIALLY_RELEASED) {
            throw new ConflictException("PAYMENT_NOT_REFUNDABLE", "Only funds still in escrow can be refunded (payment is "
                    + payment.getStatus() + ")");
        }
        List<PaymentSplit> pending = pendingSplits(payment);
        BigDecimal balance = sum(pending);
        if (balance.signum() == 0) {
            throw new ConflictException("NOTHING_TO_REFUND", "No funds remain in escrow");
        }
        BigDecimal amount = requested != null ? Currencies.require(requested, payment.getCurrency()) : balance;
        if (amount.compareTo(balance) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_EXCEEDS_BALANCE",
                    "The refund (" + amount + ") exceeds the funds still in escrow (" + balance + ")");
        }
        Refund saved = applyRefund(payment, pending, balance, amount, reason, actor.userId(),
                "refund-" + payment.getId() + "-" + idempotencyKey);
        audit.record(actor.userId(), "PAYMENT_REFUNDED", "Payment", payment.getId(),
                Map.of("escrowBalance", balance.toPlainString()),
                Map.of("refunded", amount.toPlainString(), "reason", reason == null ? "" : reason));
        return new RefundView(saved.getId(), saved.getAmount(), saved.getCurrency(), saved.getReason(), saved.getStatus(), saved.getCreatedAt());
    }

    /**
     * Cœur du remboursement (admin ou litige) : appel Stripe, écriture ESCROW → BRAND, réduction des parts encore en
     * séquestre (au prorata si partiel), statut du paiement. Le paiement doit être verrouillé par l'appelant.
     */
    private Refund applyRefund(Payment payment, List<PaymentSplit> pending, BigDecimal balance, BigDecimal amount,
                               String reason, UUID requestedBy, String stripeKey) {
        RefundData stripeRefund = gateways.forProvider(payment.getProvider()).refund(payment.getStripePaymentIntentId(), Cents.of(amount, payment.getCurrency()),
                Map.of("payment_id", payment.getId().toString()), stripeKey);
        RefundStatus status = refundStatus(stripeRefund);
        if (status == RefundStatus.FAILED) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_FAILED", "The payment provider could not refund this payment");
        }
        Refund saved = refunds.save(new Refund(payment.getId(), amount, payment.getCurrency(), reason,
                stripeRefund.id(), status, requestedBy));
        ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.BRAND, amount, reason == null ? "Refund to brand" : reason);

        boolean full = amount.compareTo(balance) == 0;
        if (full) {
            pending.forEach(PaymentSplit::markRefunded);
        } else {
            reduceProportionally(pending, amount, balance, payment.getCurrency());
        }
        splits.flush();
        if (sum(pendingSplits(payment)).signum() == 0) {
            machine.transition(payment, PaymentStatus.REFUNDED);
        }
        payments.flush();
        ledger.assertBalanced(payment.getId());
        publishRefunded(payment, amount, full);
        return saved;
    }

    // ------------------------------------------------------------------ litige

    /**
     * Règle le séquestre d'un litige (le booking n'est plus DISPUTED : l'appelant l'a fait passer à CANCELLED ou
     * COMPLETED avant) : BRAND = remboursement complet ; CREATOR = libération complète ; SPLIT = la marque récupère
     * {@code brandSharePercent} % du séquestre, le reste est libéré. Rien ne se passe si aucun fonds n'est en séquestre.
     */
    @Transactional
    public void settleDispute(UUID disputeId, UUID bookingId, DisputeDecision decision, BigDecimal brandSharePercent,
                              UUID adminId) {
        UUID paymentId = payments.findActiveIdByBookingId(bookingId).orElse(null);
        if (paymentId == null) {
            return;
        }
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow();
        if (payment.getStatus() != PaymentStatus.ESCROWED && payment.getStatus() != PaymentStatus.PARTIALLY_RELEASED) {
            return;
        }
        switch (decision) {
            case BRAND -> refundRemaining(payment, BigDecimal.ZERO, "Dispute resolved in favour of the brand");
            case CREATOR -> releaseAllPending(payment);
            case SPLIT -> {
                List<PaymentSplit> pending = pendingSplits(payment);
                BigDecimal balance = sum(pending);
                BigDecimal refund = balance.multiply(brandSharePercent).divide(BigDecimal.valueOf(100), Currencies.decimals(payment.getCurrency()), RoundingMode.HALF_UP);
                if (refund.signum() > 0 && balance.signum() > 0) {
                    applyRefund(payment, pending, balance, refund, "Dispute split: brand share " + brandSharePercent + " %",
                            adminId, "dispute-" + disputeId);
                }
                releaseAllPending(payment);
            }
        }
    }

    private void releaseAllPending(Payment payment) {
        for (PaymentSplit split : pendingSplits(payment)) {
            release(payment.getBookingId(), split.getCreatorId());
        }
    }

    /** Remboursement partiel : chaque part encore en séquestre diminue au prorata (le dernier absorbe l'arrondi). */
    private static void reduceProportionally(List<PaymentSplit> pending, BigDecimal refund, BigDecimal balance,
                                             String currency) {
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < pending.size(); i++) {
            PaymentSplit s = pending.get(i);
            BigDecimal share = i == pending.size() - 1
                    ? refund.subtract(allocated)
                    : refund.multiply(s.getAmount()).divide(balance, Currencies.decimals(currency), RoundingMode.DOWN);
            allocated = allocated.add(share);
            BigDecimal remaining = s.getAmount().subtract(share);
            if (remaining.signum() == 0) {
                s.markRefunded();
            } else {
                s.reduceTo(remaining);
            }
        }
    }

    // ------------------------------------------------------------------ créateur de campagne : remboursement et litige

    /** Ce qu'a produit le règlement de la part d'un créateur de campagne. */
    public enum CreatorSettlement { NONE, REFUNDED, RELEASED }

    /**
     * Retire un créateur après l'activation : sa part encore en séquestre est remboursée à la marque EN TOTALITÉ, commission
     * de la plateforme comprise (les frais de traitement Stripe restent à la plateforme). Réservé à l'administrateur ; la clé
     * d'idempotence rend l'opération rejouable sans double remboursement.
     */
    @Transactional
    public RefundView refundCampaignCreatorShare(UUID adminId, UUID campaignId, UUID creatorId, String reason, String idempotencyKey) {
        UUID paymentId = payments.findActiveIdByUgcCampaignId(campaignId)
                .orElseThrow(() -> new ConflictException("NO_PAYMENT", "This campaign has no payment"));
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow();
        PaymentSplit split = splits.findByPaymentIdAndCreatorId(payment.getId(), creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("payment split of creator", creatorId));
        if (split.getStatus() != SplitStatus.PENDING) {
            throw new ConflictException("SPLIT_NOT_IN_ESCROW", "This share is " + split.getStatus() + ": only funds still in escrow can be refunded");
        }
        if (payment.getStatus() != PaymentStatus.ESCROWED && payment.getStatus() != PaymentStatus.PARTIALLY_RELEASED) {
            throw new ConflictException("PAYMENT_NOT_REFUNDABLE", "Only funds still in escrow can be refunded (payment is " + payment.getStatus() + ")");
        }
        BigDecimal amount = split.getAmount();
        Refund saved = applyRefund(payment, List.of(split), amount, amount, reason, adminId, "refund-" + split.getId() + "-" + idempotencyKey);
        audit.record(adminId, "UGC_CREATOR_REFUNDED", "PaymentSplit", split.getId(),
                Map.of("escrowBalance", amount.toPlainString()), Map.of("refunded", amount.toPlainString(), "reason", reason == null ? "" : reason));
        return new RefundView(saved.getId(), saved.getAmount(), saved.getCurrency(), saved.getReason(), saved.getStatus(), saved.getCreatedAt());
    }

    /**
     * Règle la part d'un créateur de campagne après un litige : BRAND = remboursement complet ; CREATOR = libération
     * complète ; SPLIT = la marque récupère {@code brandSharePercent} % de la part, le reste est libéré (commission sur
     * la part libérée seulement). Sans effet si la part n'est plus en séquestre (campagne annulée entre-temps).
     */
    @Transactional
    public CreatorSettlement settleCampaignCreatorDispute(UUID disputeId, UUID campaignId, UUID creatorId, DisputeDecision decision,
                                                          BigDecimal brandSharePercent, UUID adminId) {
        UUID paymentId = payments.findActiveIdByUgcCampaignId(campaignId).orElse(null);
        if (paymentId == null) {
            return CreatorSettlement.NONE;
        }
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow();
        PaymentSplit split = splits.findByPaymentIdAndCreatorId(payment.getId(), creatorId).orElse(null);
        if (split == null || split.getStatus() != SplitStatus.PENDING
                || (payment.getStatus() != PaymentStatus.ESCROWED && payment.getStatus() != PaymentStatus.PARTIALLY_RELEASED)) {
            return CreatorSettlement.NONE;
        }
        BigDecimal amount = split.getAmount();
        BigDecimal refund = switch (decision) {
            case BRAND -> amount;
            case CREATOR -> BigDecimal.ZERO;
            case SPLIT -> amount.multiply(brandSharePercent).divide(BigDecimal.valueOf(100), Currencies.decimals(payment.getCurrency()), RoundingMode.HALF_UP).min(amount);
        };
        String key = "dispute-" + disputeId;
        if (refund.signum() > 0) {
            applyRefund(payment, List.of(split), amount, refund, "Dispute resolved (" + decision + ")"
                    + (decision == DisputeDecision.SPLIT ? ": brand share " + brandSharePercent + " %" : ""), adminId, key);
        }
        if (refund.compareTo(amount) == 0) {
            return CreatorSettlement.REFUNDED;
        }
        releaseCampaignCreator(campaignId, creatorId);
        return CreatorSettlement.RELEASED;
    }

    // ------------------------------------------------------------------ annulation du booking

    /**
     * Annulation du booking : paiement non abouti → PaymentIntent annulé ; fonds en séquestre → remboursés moins les
     * frais de traitement ({@code cancellation_processing_fee_percent}, retenus par la plateforme).
     */
    @Transactional
    public void onBookingCancelled(UUID bookingId) {
        var found = payments.findActiveIdByBookingId(bookingId);
        if (found.isEmpty()) {
            return;
        }
        cancelPayment(payments.findByIdForUpdate(found.get()).orElseThrow(), "Booking cancelled");
    }

    /**
     * Passerelle qui vire les fonds d'un créateur. Elle doit être celle qui a encaissé : les fonds sont chez elle. Un
     * compte de versement ouvert ailleurs ne peut pas recevoir ce paiement ; les fonds restent en séquestre.
     */
    private PaymentGateway transferGateway(Payment payment, CreatorPayoutAccount account) {
        if (account.getProvider() != payment.getProvider()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PAYOUT_PROVIDER_MISMATCH",
                    "The creator's payout account is with another payment provider than the one that collected this payment; funds stay in escrow");
        }
        return gateways.forProvider(payment.getProvider());
    }

    /** Paiement non abouti → PaymentIntent annulé ; fonds en séquestre → remboursés moins les frais de traitement. */
    private void cancelPayment(Payment payment, String reason) {
        if (payment.getStatus() == PaymentStatus.PENDING) {
            if (payment.getStripePaymentIntentId() != null) {
                gateways.forProvider(payment.getProvider()).cancelPayment(payment.getStripePaymentIntentId(), "cancel-" + payment.getId());
            }
            machine.transition(payment, PaymentStatus.FAILED);
        } else if (payment.getStatus() == PaymentStatus.ESCROWED || payment.getStatus() == PaymentStatus.PARTIALLY_RELEASED) {
            refundRemaining(payment, settings.getDecimal(PlatformSettingsService.Keys.CANCELLATION_FEE_PERCENT), reason);
        }
    }

    /** Paiement arrivé alors que le booking n'est plus payable : remboursement intégral, sans frais. */
    @Transactional
    public void refundAllBecauseBookingIsNotPayable(UUID paymentId) {
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow();
        refundRemaining(payment, BigDecimal.ZERO, "Booking no longer payable");
    }

    private void refundRemaining(Payment payment, BigDecimal feePercent, String reason) {
        List<PaymentSplit> pending = pendingSplits(payment);
        BigDecimal balance = sum(pending);
        BigDecimal fee = balance.multiply(feePercent).divide(BigDecimal.valueOf(100), Currencies.decimals(payment.getCurrency()), RoundingMode.HALF_UP);
        BigDecimal refundAmount = balance.subtract(fee);
        if (refundAmount.signum() > 0) {
            RefundData r = gateways.forProvider(payment.getProvider()).refund(payment.getStripePaymentIntentId(), Cents.of(refundAmount, payment.getCurrency()),
                    Map.of("payment_id", payment.getId().toString(), "reason", reason), "cancel-refund-" + payment.getId());
            if (refundStatus(r) == RefundStatus.FAILED) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_FAILED", "The payment provider could not refund this payment");
            }
            refunds.save(new Refund(payment.getId(), refundAmount, payment.getCurrency(), reason, r.id(), refundStatus(r), null));
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.BRAND, refundAmount, reason);
        }
        if (fee.signum() > 0) {
            ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.PLATFORM, fee, "Cancellation processing fee");
        }
        pending.forEach(PaymentSplit::markRefunded);
        splits.flush();
        machine.transition(payment, PaymentStatus.REFUNDED);
        payments.flush();
        ledger.assertBalanced(payment.getId());
        publishRefunded(payment, refundAmount, true);
        log.info("Refunded {} of payment {} ({}), kept {} as processing fee", refundAmount, payment.getId(), reason, fee);
    }

    /** Annulation d'une campagne UGC : même règle que pour un booking (frais de traitement retenus après paiement). */
    @Transactional
    public void onCampaignCancelled(UUID campaignId) {
        var found = payments.findActiveIdByUgcCampaignId(campaignId);
        if (found.isEmpty()) {
            return;
        }
        cancelPayment(payments.findByIdForUpdate(found.get()).orElseThrow(), "Campaign cancelled");
    }

    // ------------------------------------------------------------------ utilitaires

    private void publishRefunded(Payment payment, BigDecimal amount, boolean full) {
        if (payment.getUgcCampaignId() != null) {
            events.publishEvent(new CampaignPaymentRefundedEvent(payment.getUgcCampaignId(), payment.getId(), amount, full));
        } else {
            events.publishEvent(new PaymentRefundedEvent(payment.getBookingId(), payment.getId(), amount, full));
        }
    }

    /** Verrou posé avant tout chargement de l'entité (voir PaymentRepository.findActiveIdByBookingId). */
    private Payment lockedPaymentOf(UUID bookingId) {
        UUID paymentId = payments.findActiveIdByBookingId(bookingId)
                .orElseThrow(() -> new ConflictException("NO_PAYMENT", "This booking has no payment"));
        return payments.findByIdForUpdate(paymentId).orElseThrow();
    }

    private List<PaymentSplit> pendingSplits(Payment payment) {
        return splits.findByPaymentIdOrderByCreatedAtAsc(payment.getId()).stream()
                .filter(s -> s.getStatus() == SplitStatus.PENDING).toList();
    }

    private static BigDecimal sum(List<PaymentSplit> list) {
        return list.stream().map(PaymentSplit::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static RefundStatus refundStatus(RefundData r) {
        return switch (r.status()) {
            case "succeeded" -> RefundStatus.SUCCEEDED;
            case "failed", "canceled" -> RefundStatus.FAILED;
            default -> RefundStatus.PENDING;
        };
    }
}
