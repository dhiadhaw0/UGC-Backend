package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.SubscriptionDtos.BrandSubscriptionRow;
import com.yougc.dto.SubscriptionDtos.MySubscriptionView;
import com.yougc.dto.SubscriptionDtos.SubscriptionPlanCreateRequest;
import com.yougc.dto.SubscriptionDtos.SubscriptionPlanUpdateRequest;
import com.yougc.dto.SubscriptionDtos.SubscriptionPlanView;
import com.yougc.dto.SubscriptionDtos.SubscriptionPayView;
import com.yougc.dto.SubscriptionDtos.SubscriptionView;
import com.yougc.entity.Payment;
import com.yougc.enums.LedgerAccount;
import com.yougc.enums.NotificationType;
import com.yougc.enums.PaymentStatus;
import com.yougc.enums.SubscriptionStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.PaymentRepository;
import com.yougc.service.PaymentGateway.PaymentSession;
import com.yougc.util.Cents;
import com.yougc.util.Currencies;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Formules d'abonnement des marques (E4). Le catalogue est géré par l'admin ; une marque paie <b>une période (un mois) à la
 * fois, à la main</b> : pas de carte enregistrée, pas de prélèvement automatique. Pendant la période payée, le taux de
 * commission de la formule remplace le taux standard ({@link CommissionService}). Prix et taux sont copiés à la souscription :
 * modifier ou désactiver une formule ne change jamais une période déjà payée.
 *
 * <p>L'argent d'un abonnement va <b>directement à la plateforme</b> (BRAND → ESCROW → PLATFORM dans le grand livre, paiement
 * {@code RELEASED} aussitôt) : aucun créateur n'y a de part.
 */
@Service
public class SubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);
    /** Préavis du rappel « votre formule se termine bientôt ». */
    static final Duration EXPIRY_NOTICE = Duration.ofDays(3);

    private final JdbcClient jdbc;
    private final PaymentRepository payments;
    private final PaymentGateways gateways;
    private final LedgerService ledger;
    private final PaymentStateMachine machine;
    private final IdempotencyService idempotency;
    private final NotificationService notifications;
    private final AuditService audit;
    private final CommissionService commission;
    private final Clock clock;

    public SubscriptionService(JdbcClient jdbc, PaymentRepository payments, PaymentGateways gateways, LedgerService ledger,
                               PaymentStateMachine machine, IdempotencyService idempotency, NotificationService notifications,
                               AuditService audit, CommissionService commission, Clock clock) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.gateways = gateways;
        this.ledger = ledger;
        this.machine = machine;
        this.idempotency = idempotency;
        this.notifications = notifications;
        this.audit = audit;
        this.commission = commission;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ catalogue (admin)

    private static final String PLAN_SELECT = """
            SELECT id, code, name, description, monthly_price, currency, commission_percent, active, sort_order
            FROM subscription_plans""";

    private static SubscriptionPlanView mapPlan(ResultSet rs, int row) throws SQLException {
        return new SubscriptionPlanView(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("description"), rs.getBigDecimal("monthly_price"), rs.getString("currency"),
                rs.getBigDecimal("commission_percent"), rs.getBoolean("active"), rs.getInt("sort_order"));
    }

    /** Formules proposées aux marques (actives), de la moins chère à la plus chère. */
    @Transactional(readOnly = true)
    public List<SubscriptionPlanView> activePlans() {
        return jdbc.sql(PLAN_SELECT + " WHERE active ORDER BY sort_order, monthly_price, name").query(SubscriptionService::mapPlan).list();
    }

    /** Toutes les formules, y compris désactivées (admin). */
    @Transactional(readOnly = true)
    public List<SubscriptionPlanView> allPlans(Actor actor) {
        requireAdmin(actor);
        return jdbc.sql(PLAN_SELECT + " ORDER BY active DESC, sort_order, monthly_price, name").query(SubscriptionService::mapPlan).list();
    }

    @Transactional
    public SubscriptionPlanView createPlan(Actor actor, SubscriptionPlanCreateRequest request) {
        requireAdmin(actor);
        String currency = Currencies.requestedOrPlatform(request.currency());
        BigDecimal price = Currencies.checkedAmount(request.monthlyPrice(), currency);
        String code = request.code().trim();
        boolean taken = jdbc.sql("SELECT count(*) FROM subscription_plans WHERE code = :c").param("c", code).query(Long.class).single() > 0;
        if (taken) {
            throw new ConflictException("PLAN_CODE_TAKEN", "A plan with the code " + code + " already exists");
        }
        UUID id = jdbc.sql("""
                        INSERT INTO subscription_plans (code, name, description, monthly_price, currency, commission_percent, sort_order)
                        VALUES (:code, :name, :description, :price, :currency, :percent, :sort) RETURNING id""")
                .param("code", code).param("name", request.name().trim()).param("description", blankToNull(request.description()))
                .param("price", price).param("currency", currency).param("percent", request.commissionPercent())
                .param("sort", request.sortOrder() == null ? 0 : request.sortOrder()).query(UUID.class).single();
        audit.record(actor.userId(), "SUBSCRIPTION_PLAN_CREATED", "SubscriptionPlan", id, null,
                Map.of("code", code, "price", price.toPlainString(), "currency", currency,
                        "commissionPercent", request.commissionPercent().toPlainString()));
        return plan(id);
    }

    /** Modifie une formule : les périodes déjà payées gardent le prix et le taux copiés à leur souscription. */
    @Transactional
    public SubscriptionPlanView updatePlan(Actor actor, UUID planId, SubscriptionPlanUpdateRequest request) {
        requireAdmin(actor);
        SubscriptionPlanView before = plan(planId);
        BigDecimal price = Currencies.checkedAmount(request.monthlyPrice(), before.currency());
        jdbc.sql("""
                        UPDATE subscription_plans SET name = :name, description = :description, monthly_price = :price,
                               commission_percent = :percent, sort_order = :sort, active = :active, updated_at = now()
                         WHERE id = :id""")
                .param("name", request.name().trim()).param("description", blankToNull(request.description()))
                .param("price", price).param("percent", request.commissionPercent())
                .param("sort", request.sortOrder() == null ? before.sortOrder() : request.sortOrder())
                .param("active", request.active()).param("id", planId).update();
        audit.record(actor.userId(), "SUBSCRIPTION_PLAN_UPDATED", "SubscriptionPlan", planId,
                Map.of("price", before.monthlyPrice().toPlainString(), "commissionPercent", before.commissionPercent().toPlainString(),
                        "active", String.valueOf(before.active())),
                Map.of("price", price.toPlainString(), "commissionPercent", request.commissionPercent().toPlainString(),
                        "active", String.valueOf(request.active())));
        return plan(planId);
    }

    private SubscriptionPlanView plan(UUID id) {
        return jdbc.sql(PLAN_SELECT + " WHERE id = :id").param("id", id).query(SubscriptionService::mapPlan).optional()
                .orElseThrow(() -> new ResourceNotFoundException("subscription plan", id));
    }

    // ------------------------------------------------------------------ souscrire (marque)

    /**
     * Crée la période à payer et son paiement. Clé d'idempotence obligatoire. Une marque a au plus une période en attente de
     * paiement ; elle ne change de formule qu'à la fin de la période payée (renouveler la même formule est toujours possible,
     * une fois d'avance).
     */
    @Transactional
    public SubscriptionPayView subscribe(Actor actor, UUID planId, String idempotencyKey) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand subscribes to a plan");
        }
        return idempotency.execute(actor.userId(), "subscription.pay", idempotencyKey, IdempotencyService.hashOf(planId),
                SubscriptionPayView.class, () -> doSubscribe(actor, planId));
    }

    private SubscriptionPayView doSubscribe(Actor actor, UUID planId) {
        UUID brandId = brandIdOf(actor.userId());
        // La marque est verrouillée : deux demandes simultanées ne créent pas deux périodes en attente.
        jdbc.sql("SELECT id FROM brands WHERE id = :id FOR UPDATE").param("id", brandId).query(UUID.class).single();
        SubscriptionPlanView plan = plan(planId);
        if (!plan.active()) {
            throw new ConflictException("PLAN_NOT_AVAILABLE", "This plan is no longer offered");
        }
        Instant now = clock.instant();

        // Une période déjà en attente : la même formule reprend son paiement, une autre l'annule.
        var pending = jdbc.sql("SELECT id, plan_id FROM brand_subscriptions WHERE brand_id = :b AND status = 'PENDING'")
                .param("b", brandId).query((rs, i) -> new Object[]{rs.getObject("id", UUID.class), rs.getObject("plan_id", UUID.class)})
                .optional();
        if (pending.isPresent()) {
            UUID pendingId = (UUID) pending.get()[0];
            UUID paymentId = jdbc.sql("SELECT id FROM payments WHERE subscription_id = :s AND status = 'PENDING'")
                    .param("s", pendingId).query(UUID.class).optional().orElse(null);
            if (planId.equals(pending.get()[1]) && paymentId != null) {
                Payment existing = payments.findByIdForUpdate(paymentId).orElseThrow();
                PaymentSession session = gateways.forProvider(existing.getProvider()).retrievePayment(existing.getStripePaymentIntentId());
                return payView(pendingId, existing, session);
            }
            abandon(pendingId, paymentId);
        }

        // Une formule en cours : on ne change pas de formule en cours de période ; on peut renouveler la même, une fois.
        var current = jdbc.sql("""
                        SELECT plan_id, period_start, period_end FROM brand_subscriptions
                         WHERE brand_id = :b AND status = 'ACTIVE' AND period_end > :now ORDER BY period_end DESC""")
                .param("b", brandId).param("now", Timestamp.from(now))
                .query((rs, i) -> new Object[]{rs.getObject("plan_id", UUID.class), rs.getTimestamp("period_start").toInstant()}).list();
        if (!current.isEmpty()) {
            if (current.stream().anyMatch(c -> !planId.equals(c[0]))) {
                throw new ConflictException("SUBSCRIPTION_ACTIVE", "A plan is already running: change plan once the paid period ends");
            }
            if (current.stream().anyMatch(c -> ((Instant) c[1]).isAfter(now))) {
                throw new ConflictException("SUBSCRIPTION_ALREADY_RENEWED", "This plan is already renewed for the next period");
            }
        }

        UUID id = jdbc.sql("""
                        INSERT INTO brand_subscriptions (brand_id, plan_id, price, currency, commission_percent)
                        VALUES (:brand, :plan, :price, :currency, :percent) RETURNING id""")
                .param("brand", brandId).param("plan", planId).param("price", plan.monthlyPrice())
                .param("currency", plan.currency()).param("percent", plan.commissionPercent()).query(UUID.class).single();
        Payment payment = payments.saveAndFlush(Payment.forSubscription(id, brandId, plan.monthlyPrice(), plan.currency()));
        PaymentGateway gateway = gateways.active();
        PaymentSession session = gateway.createPayment(Cents.of(plan.monthlyPrice(), plan.currency()), plan.currency(),
                "subscription_" + id, Map.of("subscription_id", id.toString(), "payment_id", payment.getId().toString()),
                "pay-" + payment.getId());
        payment.attachPaymentIntent(gateway.provider(), session.id());
        payments.flush();
        return payView(id, payment, session);
    }

    private static SubscriptionPayView payView(UUID subscriptionId, Payment payment, PaymentSession session) {
        return new SubscriptionPayView(subscriptionId, payment.getId(), session.id(), session.clientSecret(), payment.getAmount(),
                payment.getCurrency(), payment.getStatus());
    }

    /** Abandonne une période jamais payée : paiement annulé chez la passerelle, période échouée. */
    private void abandon(UUID subscriptionId, UUID paymentId) {
        if (paymentId != null) {
            Payment p = payments.findByIdForUpdate(paymentId).orElseThrow();
            if (p.getStatus() == PaymentStatus.PENDING) {
                if (p.getStripePaymentIntentId() != null) {
                    gateways.forProvider(p.getProvider()).cancelPayment(p.getStripePaymentIntentId(), "cancel-" + p.getId());
                }
                machine.transition(p, PaymentStatus.FAILED);
            }
        }
        jdbc.sql("UPDATE brand_subscriptions SET status = 'FAILED', updated_at = now() WHERE id = :id AND status = 'PENDING'")
                .param("id", subscriptionId).update();
    }

    // ------------------------------------------------------------------ webhook

    /**
     * Le paiement est reçu (appelé par {@code PaymentService}, paiement verrouillé, déjà ESCROWED et BRAND → ESCROW écrit) :
     * la période démarre maintenant, ou à la fin de la période en cours si la marque renouvelle d'avance ; l'argent va à la
     * plateforme.
     */
    @Transactional
    public void onFunded(Payment payment) {
        UUID id = payment.getSubscriptionId();
        var row = jdbc.sql("SELECT brand_id, plan_id FROM brand_subscriptions WHERE id = :id FOR UPDATE").param("id", id)
                .query((rs, i) -> new UUID[]{rs.getObject("brand_id", UUID.class), rs.getObject("plan_id", UUID.class)}).single();
        // Microsecondes : précision de la base, pour que la relecture compare exactement ce qui a été écrit.
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant lastEnd = jdbc.sql("SELECT max(period_end) FROM brand_subscriptions WHERE brand_id = :b AND status = 'ACTIVE'")
                .param("b", row[0]).query(Timestamp.class).optional().map(Timestamp::toInstant).orElse(now);
        Instant start = lastEnd.isAfter(now) ? lastEnd : now;
        Instant end = start.atZone(ZoneOffset.UTC).plusMonths(1).toInstant();
        jdbc.sql("""
                        UPDATE brand_subscriptions SET status = 'ACTIVE', period_start = :start, period_end = :end, paid_at = :now,
                               updated_at = now() WHERE id = :id""")
                .param("start", Timestamp.from(start)).param("end", Timestamp.from(end)).param("now", Timestamp.from(now))
                .param("id", id).update();

        ledger.move(payment, LedgerAccount.ESCROW, LedgerAccount.PLATFORM, payment.getAmount(), "Brand subscription");
        machine.transition(payment, PaymentStatus.RELEASED);
        payments.flush();
        ledger.assertBalanced(payment.getId());

        String planName = jdbc.sql("SELECT name FROM subscription_plans WHERE id = :id").param("id", row[1]).query(String.class).single();
        notifications.notify(brandUserId(row[0]), NotificationType.SUBSCRIPTION_ACTIVATED, planName,
                Map.of("subscriptionId", id.toString()));
    }

    /** Le PaymentIntent ne pourra plus aboutir : la période est abandonnée (la marque peut recommencer). */
    @Transactional
    public void onFailed(Payment payment) {
        jdbc.sql("UPDATE brand_subscriptions SET status = 'FAILED', updated_at = now() WHERE id = :id AND status = 'PENDING'")
                .param("id", payment.getSubscriptionId()).update();
    }

    // ------------------------------------------------------------------ lecture

    private static final String SUB_SELECT = """
            SELECT s.id, s.plan_id, p.name AS plan_name, s.status, s.price, s.currency, s.commission_percent, s.period_start,
                   s.period_end, s.paid_at
            FROM brand_subscriptions s JOIN subscription_plans p ON p.id = s.plan_id""" + " ";

    private static SubscriptionView mapSub(ResultSet rs, int row) throws SQLException {
        return new SubscriptionView(rs.getObject("id", UUID.class), rs.getObject("plan_id", UUID.class), rs.getString("plan_name"),
                SubscriptionStatus.valueOf(rs.getString("status")), rs.getBigDecimal("price"), rs.getString("currency"),
                rs.getBigDecimal("commission_percent"), instant(rs, "period_start"), instant(rs, "period_end"), instant(rs, "paid_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    /** Ma formule en cours, la période déjà payée d'avance (le cas échéant) et les taux que le serveur applique. */
    @Transactional(readOnly = true)
    public MySubscriptionView mine(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand has a subscription");
        }
        UUID brandId = brandIdOf(actor.userId());
        Timestamp now = Timestamp.from(clock.instant());
        SubscriptionView current = jdbc.sql(SUB_SELECT + """
                         WHERE s.brand_id = :b AND s.status = 'ACTIVE' AND s.period_start <= :now AND s.period_end > :now
                         ORDER BY s.period_start DESC LIMIT 1""").param("b", brandId).param("now", now)
                .query(SubscriptionService::mapSub).optional().orElse(null);
        SubscriptionView next = jdbc.sql(SUB_SELECT + """
                         WHERE s.brand_id = :b AND s.status = 'ACTIVE' AND s.period_start > :now
                         ORDER BY s.period_start LIMIT 1""").param("b", brandId).param("now", now)
                .query(SubscriptionService::mapSub).optional().orElse(null);
        return new MySubscriptionView(current, next, commission.percentFor(brandId), commission.standardPercent());
    }

    /** Une période (la marque propriétaire ou l'admin) : sert à confirmer un paiement. */
    @Transactional(readOnly = true)
    public SubscriptionView get(Actor actor, UUID id) {
        SubscriptionView view = jdbc.sql(SUB_SELECT + " WHERE s.id = :id").param("id", id).query(SubscriptionService::mapSub)
                .optional().orElseThrow(() -> new ResourceNotFoundException("subscription", id));
        if (!actor.isAdmin()) {
            UUID owner = jdbc.sql("SELECT brand_id FROM brand_subscriptions WHERE id = :id").param("id", id).query(UUID.class).single();
            if (!actor.isBrand() || !owner.equals(brandIdOf(actor.userId()))) {
                throw new ResourceNotFoundException("subscription", id);
            }
        }
        return view;
    }

    @Transactional(readOnly = true)
    public PageResponse<BrandSubscriptionRow> adminList(Actor actor, SubscriptionStatus status, Pageable pageable) {
        requireAdmin(actor);
        String where = status == null ? "" : " WHERE s.status = :status";
        var count = jdbc.sql("SELECT count(*) FROM brand_subscriptions s" + where);
        var list = jdbc.sql("""
                SELECT s.id, s.brand_id, b.company_name, s.plan_id, p.name AS plan_name, s.status, s.price, s.currency,
                       s.commission_percent, s.period_start, s.period_end
                FROM brand_subscriptions s JOIN subscription_plans p ON p.id = s.plan_id JOIN brands b ON b.id = s.brand_id""" + where
                + " ORDER BY s.created_at DESC, s.id LIMIT :limit OFFSET :offset");
        if (status != null) {
            count.param("status", status.name());
            list.param("status", status.name());
        }
        long total = count.query(Long.class).single();
        List<BrandSubscriptionRow> content = list.param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query((rs, i) -> new BrandSubscriptionRow(rs.getObject("id", UUID.class), rs.getObject("brand_id", UUID.class),
                        rs.getString("company_name"), rs.getObject("plan_id", UUID.class), rs.getString("plan_name"),
                        SubscriptionStatus.valueOf(rs.getString("status")), rs.getBigDecimal("price"), rs.getString("currency"),
                        rs.getBigDecimal("commission_percent"), instant(rs, "period_start"), instant(rs, "period_end"))).list();
        int pages = (int) Math.ceil(total / (double) pageable.getPageSize());
        return new PageResponse<>(content, pageable.getPageNumber(), pageable.getPageSize(), total, pages);
    }

    // ------------------------------------------------------------------ entretien (job)

    /**
     * Passe les périodes échues à {@code EXPIRED} et prévient les marques : une fois à l'approche de la fin, une fois à
     * l'échéance. Aucun des deux messages n'est envoyé à une marque qui a déjà renouvelé d'avance. Le taux ne dépend pas de
     * ce job : {@link CommissionService} compare toujours les dates.
     *
     * @return le nombre de périodes expirées
     */
    @Transactional
    public int runMaintenance() {
        Instant now = clock.instant();
        Timestamp ts = Timestamp.from(now);

        var soon = jdbc.sql("""
                        SELECT s.id, s.brand_id, p.name FROM brand_subscriptions s JOIN subscription_plans p ON p.id = s.plan_id
                         WHERE s.status = 'ACTIVE' AND s.period_end > :now AND s.period_end <= :limit
                           AND s.expiring_notified_at IS NULL
                           AND NOT EXISTS (SELECT 1 FROM brand_subscriptions n WHERE n.brand_id = s.brand_id AND n.status = 'ACTIVE'
                                           AND n.period_start >= s.period_end)""")
                .param("now", ts).param("limit", Timestamp.from(now.plus(EXPIRY_NOTICE)))
                .query((rs, i) -> new Object[]{rs.getObject("id", UUID.class), rs.getObject("brand_id", UUID.class), rs.getString("name")}).list();
        for (Object[] s : soon) {
            jdbc.sql("UPDATE brand_subscriptions SET expiring_notified_at = :now WHERE id = :id").param("now", ts).param("id", s[0]).update();
            notifications.notify(brandUserId((UUID) s[1]), NotificationType.SUBSCRIPTION_EXPIRING, (String) s[2],
                    Map.of("subscriptionId", s[0].toString()));
        }

        var ended = jdbc.sql("""
                        SELECT s.id, s.brand_id, p.name,
                               EXISTS (SELECT 1 FROM brand_subscriptions n WHERE n.brand_id = s.brand_id AND n.status = 'ACTIVE'
                                       AND n.period_end > :now) AS renewed
                          FROM brand_subscriptions s JOIN subscription_plans p ON p.id = s.plan_id
                         WHERE s.status = 'ACTIVE' AND s.period_end <= :now""")
                .param("now", ts)
                .query((rs, i) -> new Object[]{rs.getObject("id", UUID.class), rs.getObject("brand_id", UUID.class), rs.getString("name"),
                        rs.getBoolean("renewed")}).list();
        for (Object[] s : ended) {
            jdbc.sql("UPDATE brand_subscriptions SET status = 'EXPIRED', updated_at = now() WHERE id = :id").param("id", s[0]).update();
            if (!(Boolean) s[3]) {
                notifications.notify(brandUserId((UUID) s[1]), NotificationType.SUBSCRIPTION_EXPIRED, (String) s[2],
                        Map.of("subscriptionId", s[0].toString()));
            }
        }
        if (!ended.isEmpty()) {
            log.info("{} brand subscription period(s) expired", ended.size());
        }
        return ended.size();
    }

    // ------------------------------------------------------------------ utilitaires

    private UUID brandIdOf(UUID userId) {
        return jdbc.sql("SELECT id FROM brands WHERE user_id = :u").param("u", userId).query(UUID.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("brand profile", userId));
    }

    private UUID brandUserId(UUID brandId) {
        return jdbc.sql("SELECT user_id FROM brands WHERE id = :id").param("id", brandId).query(UUID.class).single();
    }

    private static void requireAdmin(Actor actor) {
        if (!actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only an administrator manages subscription plans");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
