package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.GratuityDtos.GratuityCreateRequest;
import com.yougc.dto.GratuityDtos.GratuityPayView;
import com.yougc.dto.GratuityDtos.GratuityView;
import com.yougc.dto.PaymentDtos.BookingPaymentInfo;
import com.yougc.dto.PaymentDtos.MemberShare;
import com.yougc.entity.Payment;
import com.yougc.entity.PaymentSplit;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.GratuityKind;
import com.yougc.enums.GratuityStatus;
import com.yougc.enums.NotificationType;
import com.yougc.event.PaymentEvents.GratuityPaidEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.PaymentRepository;
import com.yougc.repository.PaymentSplitRepository;
import com.yougc.service.PaymentGateway.PaymentSession;
import com.yougc.util.Cents;
import com.yougc.util.Currencies;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pourboires et bonus (E3). La marque d'une réservation <b>terminée</b> remercie un créateur de l'équipe : un paiement
 * distinct passe par la passerelle active (même parcours qu'un paiement de réservation), et à sa réception le montant est
 * <b>libéré aussitôt</b> au créateur, sans séquestre (la prestation est déjà livrée et approuvée). Commission : réglage
 * {@code gratuity_commission_percent} (0 par défaut) ; la retenue à la source s'applique comme pour toute part.
 * Si le compte Stripe du créateur n'est pas prêt, le montant est crédité à son portefeuille : le webhook n'échoue jamais.
 * Un pourboire payé est définitif (ni remboursement ni litige).
 */
@Service
public class GratuityService {

    private final JdbcClient jdbc;
    private final PaymentRepository payments;
    private final PaymentSplitRepository splits;
    private final PaymentGateways gateways;
    private final BookingService bookings;
    private final EscrowService escrow;
    private final PlatformSettingsService settings;
    private final IdempotencyService idempotency;
    private final NotificationService notifications;
    private final ApplicationEventPublisher events;

    public GratuityService(JdbcClient jdbc, PaymentRepository payments, PaymentSplitRepository splits,
                           PaymentGateways gateways, BookingService bookings, EscrowService escrow,
                           PlatformSettingsService settings, IdempotencyService idempotency,
                           NotificationService notifications, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.splits = splits;
        this.gateways = gateways;
        this.bookings = bookings;
        this.escrow = escrow;
        this.settings = settings;
        this.idempotency = idempotency;
        this.notifications = notifications;
        this.events = events;
    }

    // ------------------------------------------------------------------ POST /bookings/{id}/gratuities

    /** Crée le pourboire / bonus et son paiement ; renvoie le {@code client_secret}. Clé d'idempotence obligatoire. */
    @Transactional
    public GratuityPayView start(Actor actor, UUID bookingId, GratuityCreateRequest request, String idempotencyKey) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the brand of a booking can tip");
        }
        return idempotency.execute(actor.userId(), "gratuity.pay", idempotencyKey,
                IdempotencyService.hashOf(bookingId, request.creatorId(), request.kind(), request.amount().toPlainString(),
                        request.message() == null ? "" : request.message()),
                GratuityPayView.class, () -> doStart(actor, bookingId, request));
    }

    private GratuityPayView doStart(Actor actor, UUID bookingId, GratuityCreateRequest request) {
        BookingPaymentInfo info = bookings.paymentInfoForUpdate(actor, bookingId); // contrôle l'accès et verrouille
        if (info.status() != BookingStatus.COMPLETED) {
            throw new ConflictException("BOOKING_NOT_COMPLETED", "A tip or bonus can only be given once the booking is completed");
        }
        List<MemberShare> team = bookings.acceptedShares(bookingId);
        if (team.stream().noneMatch(m -> m.creatorId().equals(request.creatorId()))) {
            throw new BusinessRuleException("CREATOR_NOT_IN_BOOKING", "This creator is not part of the booking");
        }
        String currency = info.currency();
        BigDecimal amount = Currencies.checkedAmount(request.amount(), currency);
        String message = request.message() == null || request.message().isBlank() ? null : request.message().trim();
        UUID id = jdbc.sql("""
                        INSERT INTO gratuities (booking_id, brand_id, creator_id, kind, amount, currency, message)
                        VALUES (:booking, :brand, :creator, :kind, :amount, :currency, :message) RETURNING id""")
                .param("booking", bookingId).param("brand", info.brandId()).param("creator", request.creatorId())
                .param("kind", request.kind().name()).param("amount", amount).param("currency", currency)
                .param("message", message).query(UUID.class).single();
        // Un pourboire a son propre taux (réglage dédié, 0 par défaut) : la formule d'abonnement ne s'y applique pas.
        BigDecimal percent = settings.getDecimal(PlatformSettingsService.Keys.GRATUITY_COMMISSION_PERCENT);
        BigDecimal fee = amount.multiply(percent)
                .divide(BigDecimal.valueOf(100), Currencies.decimals(currency), RoundingMode.HALF_UP);
        Payment payment = payments.saveAndFlush(Payment.forGratuity(id, info.brandId(), amount, fee, currency)
                .withFeePercent(percent));
        PaymentGateway gateway = gateways.active();
        PaymentSession pi = gateway.createPayment(Cents.of(amount, currency), currency, "gratuity_" + id,
                Map.of("gratuity_id", id.toString(), "payment_id", payment.getId().toString()), "pay-" + payment.getId());
        payment.attachPaymentIntent(gateway.provider(), pi.id());
        payments.flush();
        return new GratuityPayView(id, payment.getId(), pi.id(), pi.clientSecret(), amount, currency, payment.getStatus());
    }

    // ------------------------------------------------------------------ webhook

    /**
     * Le paiement est reçu (appelé par {@code PaymentService}, paiement verrouillé, déjà ESCROWED et BRAND → ESCROW
     * écrit) : une part pour le créateur, libérée aussitôt.
     */
    @Transactional
    public void onFunded(Payment payment) {
        UUID id = payment.getGratuityId();
        var row = jdbc.sql("SELECT booking_id, creator_id, kind, message FROM gratuities WHERE id = :id FOR UPDATE")
                .param("id", id).query((rs, i) -> new Object[]{rs.getObject("booking_id", UUID.class),
                        rs.getObject("creator_id", UUID.class), rs.getString("kind"), rs.getString("message")}).single();
        UUID bookingId = (UUID) row[0];
        UUID creatorId = (UUID) row[1];
        MemberShare member = bookings.acceptedShares(bookingId).stream().filter(m -> m.creatorId().equals(creatorId)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Creator " + creatorId + " left the booking " + bookingId + " before the tip was paid"));
        PaymentSplit split = splits.saveAndFlush(PaymentSplit.forGratuity(payment.getId(), creatorId, id, member.memberId(), payment.getAmount()));
        escrow.releaseGratuity(payment, split);
        jdbc.sql("UPDATE gratuities SET status = 'PAID', paid_at = now(), updated_at = now() WHERE id = :id").param("id", id).update();
        UUID userId = jdbc.sql("SELECT user_id FROM creators WHERE id = :id").param("id", creatorId).query(UUID.class).single();
        notifications.notify(userId, NotificationType.GRATUITY_RECEIVED,
                payment.getAmount().toPlainString() + " " + payment.getCurrency(),
                Map.of("bookingId", bookingId.toString(), "gratuityId", id.toString()));
        events.publishEvent(new GratuityPaidEvent(id, payment.getId(), creatorId));
    }

    /** Le PaymentIntent ne pourra plus aboutir : le pourboire est abandonné (la marque peut en refaire un). */
    @Transactional
    public void onFailed(Payment payment) {
        jdbc.sql("UPDATE gratuities SET status = 'FAILED', updated_at = now() WHERE id = :id AND status = 'PENDING'")
                .param("id", payment.getGratuityId()).update();
    }

    // ------------------------------------------------------------------ lecture

    private static final String SELECT = """
            SELECT g.id, g.booking_id, g.creator_id, c.display_name, g.kind, g.amount, g.currency, g.message, g.status,
                   g.paid_at, g.created_at
            FROM gratuities g JOIN creators c ON c.id = g.creator_id""";

    private static GratuityView map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new GratuityView(rs.getObject("id", UUID.class), rs.getObject("booking_id", UUID.class),
                rs.getObject("creator_id", UUID.class), rs.getString("display_name"), GratuityKind.valueOf(rs.getString("kind")),
                rs.getBigDecimal("amount"), rs.getString("currency").trim(), rs.getString("message"),
                GratuityStatus.valueOf(rs.getString("status")),
                rs.getTimestamp("paid_at") == null ? null : rs.getTimestamp("paid_at").toInstant(),
                rs.getTimestamp("created_at").toInstant());
    }

    /** Un pourboire : sa marque ou son créateur ; 404 pour un tiers. */
    @Transactional(readOnly = true)
    public GratuityView get(Actor actor, UUID id) {
        GratuityView v = jdbc.sql(SELECT + " WHERE g.id = :id").param("id", id).query(GratuityService::map).optional()
                .orElseThrow(() -> new ResourceNotFoundException("gratuity", id));
        if (!actor.isAdmin() && !isBrandOf(actor, v.bookingId()) && !isCreator(actor, v.creatorId())) {
            throw new ResourceNotFoundException("gratuity", id);
        }
        return v;
    }

    /** Les pourboires d'une réservation payés ou en cours : la marque les voit tous, un créateur seulement les siens. */
    @Transactional(readOnly = true)
    public List<GratuityView> ofBooking(Actor actor, UUID bookingId) {
        boolean brand = isBrandOf(actor, bookingId);
        if (!brand && !actor.isAdmin() && !actor.isCreator()) {
            throw new ResourceNotFoundException("booking", bookingId);
        }
        List<GratuityView> all = jdbc.sql(SELECT + " WHERE g.booking_id = :b AND g.status <> 'FAILED' ORDER BY g.created_at DESC")
                .param("b", bookingId).query(GratuityService::map).list();
        if (brand || actor.isAdmin()) {
            return all;
        }
        List<GratuityView> mine = all.stream().filter(g -> isCreator(actor, g.creatorId())).toList();
        if (mine.isEmpty() && !isMemberUser(actor, bookingId)) {
            throw new ResourceNotFoundException("booking", bookingId);
        }
        return mine;
    }

    private boolean isBrandOf(Actor actor, UUID bookingId) {
        return actor.isBrand() && jdbc.sql("SELECT EXISTS (SELECT 1 FROM bookings b JOIN brands br ON br.id = b.brand_id WHERE b.id = :b AND br.user_id = :u)")
                .param("b", bookingId).param("u", actor.userId()).query(Boolean.class).single();
    }

    private boolean isCreator(Actor actor, UUID creatorId) {
        return actor.isCreator() && jdbc.sql("SELECT EXISTS (SELECT 1 FROM creators WHERE id = :c AND user_id = :u)")
                .param("c", creatorId).param("u", actor.userId()).query(Boolean.class).single();
    }

    private boolean isMemberUser(Actor actor, UUID bookingId) {
        return actor.isCreator() && jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM booking_members m JOIN creators c ON c.id = m.creator_id
                                        WHERE m.booking_id = :b AND c.user_id = :u)""")
                .param("b", bookingId).param("u", actor.userId()).query(Boolean.class).single();
    }
}
