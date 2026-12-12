package com.yougc.service;

import com.yougc.dto.Actor;
import com.yougc.dto.PageResponse;
import com.yougc.dto.RetainerDtos.RetainerCycleView;
import com.yougc.dto.RetainerDtos.RetainerEndRequest;
import com.yougc.dto.RetainerDtos.RetainerProposeRequest;
import com.yougc.dto.RetainerDtos.RetainerView;
import com.yougc.entity.Booking;
import com.yougc.enums.BookingSource;
import com.yougc.enums.CreativeRole;
import com.yougc.enums.NotificationType;
import com.yougc.enums.RetainerStatus;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.util.Currencies;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Engagement mensuel (E3) : une marque et un créateur conviennent d'un forfait par mois. Une fois accepté, <b>chaque mois
 * l'application crée une réservation</b> (créateur déjà accepté, au prix convenu) et prévient la marque de la payer : le
 * paiement, le séquestre, la livraison, les avis et les litiges sont ceux de toute réservation. <b>Aucun prélèvement
 * automatique, aucune carte enregistrée</b> : la marque paie chaque mensualité à la main ; une mensualité impayée
 * reste une réservation en attente, sans effet sur les suivantes. L'un ou l'autre peut y mettre fin ; les réservations
 * déjà créées restent.
 */
@Service
public class RetainerService {

    /** Combien de mensualités rattrape un passage du job (une panne prolongée ne crée pas dix réservations d'un coup). */
    static final int MAX_CATCH_UP = 3;
    private static final int MAX_MONTHS = 60;

    private final JdbcClient jdbc;
    private final DirectBookingService directBookings;
    private final PayoutAccountService payouts;
    private final NotificationService notifications;
    private final Clock clock;

    public RetainerService(JdbcClient jdbc, DirectBookingService directBookings, PayoutAccountService payouts,
                           NotificationService notifications, Clock clock) {
        this.jdbc = jdbc;
        this.directBookings = directBookings;
        this.payouts = payouts;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ marque : propose

    @Transactional
    public RetainerView propose(Actor actor, RetainerProposeRequest request) {
        requireBrand(actor);
        UUID brandId = brandIdOf(actor.userId());
        UUID creatorUserId = jdbc.sql("SELECT user_id FROM creators WHERE id = :id AND verification_status = 'VERIFIED' AND deleted_at IS NULL")
                .param("id", request.creatorId()).query(UUID.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("creator", request.creatorId()));
        LocalDate today = today();
        if (request.startDate().isBefore(today)) {
            throw new BusinessRuleException("RETAINER_START_IN_THE_PAST", "The first month cannot start in the past");
        }
        if (request.endDate() != null && (request.endDate().isBefore(request.startDate())
                || request.endDate().isAfter(request.startDate().plusMonths(MAX_MONTHS)))) {
            throw new BusinessRuleException("RETAINER_END_INVALID", "The end date must follow the start date by at most " + MAX_MONTHS + " months");
        }
        BigDecimal amount = Currencies.checkedAmount(request.monthlyAmount(), Currencies.PLATFORM);
        UUID id = jdbc.sql("""
                        INSERT INTO retainers (brand_id, creator_id, title, description, monthly_amount, currency, delivery_days,
                                               start_date, end_date)
                        VALUES (:brand, :creator, :title, :description, :amount, :currency, :days, :start, :end) RETURNING id""")
                .param("brand", brandId).param("creator", request.creatorId()).param("title", request.title().trim())
                .param("description", blankToNull(request.description())).param("amount", amount)
                .param("currency", Currencies.PLATFORM).param("days", request.deliveryDays())
                .param("start", request.startDate()).param("end", request.endDate()).query(UUID.class).single();
        notifications.notify(creatorUserId, NotificationType.RETAINER_PROPOSED, request.title().trim(),
                Map.of("retainerId", id.toString()));
        return view(id);
    }

    // ------------------------------------------------------------------ créateur : répond

    /** Le créateur accepte : l'engagement devient actif et la première réservation est créée si le mois a commencé. */
    @Transactional
    public RetainerView accept(Actor actor, UUID id) {
        requireCreator(actor);
        Row r = locked(id);
        requireCreatorOf(actor, r);
        requireStatus(r, RetainerStatus.PROPOSED);
        if (!payouts.isPayable(r.creatorId())) {
            throw new BusinessRuleException("CREATOR_NOT_PAYABLE",
                    "Choose how you are paid (Stripe account or wallet) before accepting a retainer");
        }
        jdbc.sql("UPDATE retainers SET status = 'ACTIVE', next_cycle_on = start_date, updated_at = now() WHERE id = :id")
                .param("id", id).update();
        generateDue(id);
        notifications.notify(brandUserId(r.brandId()), NotificationType.RETAINER_ACCEPTED, r.title(),
                Map.of("retainerId", id.toString()));
        return view(id);
    }

    @Transactional
    public RetainerView decline(Actor actor, UUID id) {
        requireCreator(actor);
        Row r = locked(id);
        requireCreatorOf(actor, r);
        requireStatus(r, RetainerStatus.PROPOSED);
        jdbc.sql("UPDATE retainers SET status = 'DECLINED', updated_at = now() WHERE id = :id").param("id", id).update();
        notifications.notify(brandUserId(r.brandId()), NotificationType.RETAINER_DECLINED, r.title(),
                Map.of("retainerId", id.toString()));
        return view(id);
    }

    // ------------------------------------------------------------------ fin

    /** La marque ou le créateur met fin à l'engagement : plus aucune réservation ne sera créée ; l'existant reste. */
    @Transactional
    public RetainerView end(Actor actor, UUID id, RetainerEndRequest request) {
        Row r = locked(id);
        boolean brand = actor.isBrand() && brandUserId(r.brandId()).equals(actor.userId());
        boolean creator = actor.isCreator() && creatorUserId(r.creatorId()).equals(actor.userId());
        if (!brand && !creator) {
            throw new ResourceNotFoundException("retainer", id);
        }
        if (r.status() == RetainerStatus.ACTIVE || (r.status() == RetainerStatus.PROPOSED && brand)) {
            String reason = request == null ? null : blankToNull(request.reason());
            jdbc.sql("UPDATE retainers SET status = 'ENDED', next_cycle_on = NULL, ended_reason = :reason, updated_at = now() WHERE id = :id")
                    .param("reason", reason).param("id", id).update();
            UUID other = brand ? creatorUserId(r.creatorId()) : brandUserId(r.brandId());
            notifications.notify(other, NotificationType.RETAINER_ENDED, r.title(), Map.of("retainerId", id.toString()));
            return view(id);
        }
        throw new ConflictException("RETAINER_NOT_ENDABLE", "This retainer is " + r.status() + " and cannot be ended");
    }

    // ------------------------------------------------------------------ mensualités (job quotidien)

    /** Les engagements actifs dont une mensualité est due. */
    @Transactional(readOnly = true)
    public List<UUID> dueIds(int limit) {
        return jdbc.sql("SELECT id FROM retainers WHERE status = 'ACTIVE' AND next_cycle_on <= :today ORDER BY next_cycle_on LIMIT :limit")
                .param("today", today()).param("limit", limit).query(UUID.class).list();
    }

    /**
     * Crée les mensualités dues d'un engagement (au plus {@value #MAX_CATCH_UP} par passage), chacune une réservation
     * directe ; passé la date de fin, l'engagement se termine. Idempotent : l'engagement est verrouillé et la mensualité
     * ({@code retainer_id}, jour) est unique. Renvoie le nombre de réservations créées.
     */
    @Transactional
    public int generateDue(UUID id) {
        Row r = locked(id);
        if (r.status() != RetainerStatus.ACTIVE || r.nextCycleOn() == null) {
            return 0;
        }
        int created = 0;
        LocalDate next = r.nextCycleOn();
        LocalDate today = today();
        while (!next.isAfter(today) && created < MAX_CATCH_UP) {
            if (r.endDate() != null && next.isAfter(r.endDate())) {
                jdbc.sql("UPDATE retainers SET status = 'ENDED', next_cycle_on = NULL, ended_reason = 'END_DATE_REACHED', updated_at = now() WHERE id = :id")
                        .param("id", id).update();
                notifications.notify(brandUserId(r.brandId()), NotificationType.RETAINER_ENDED, r.title(),
                        Map.of("retainerId", id.toString()));
                return created;
            }
            UUID cycleId = UUID.randomUUID();
            CreativeRole role = CreativeRole.valueOf(jdbc.sql("SELECT primary_role FROM creators WHERE id = :id")
                    .param("id", r.creatorId()).query(String.class).single());
            Booking booking = directBookings.create(r.brandId(), r.creatorId(), role, r.amount(),
                    r.title() + " · " + next.toString().substring(0, 7), r.deliveryDays(), BookingSource.RETAINER, cycleId,
                    brandUserId(r.brandId()));
            jdbc.sql("INSERT INTO retainer_cycles (id, retainer_id, period_month, booking_id) VALUES (:id, :retainer, :due, :booking)")
                    .param("id", cycleId).param("retainer", id).param("due", next).param("booking", booking.getId()).update();
            notifications.notify(brandUserId(r.brandId()), NotificationType.RETAINER_CYCLE_DUE, r.title(),
                    Map.of("retainerId", id.toString(), "bookingId", booking.getId().toString()));
            created++;
            next = r.startDate().plusMonths(monthsBetween(r.startDate(), next) + 1L);
        }
        jdbc.sql("UPDATE retainers SET next_cycle_on = :next, updated_at = now() WHERE id = :id")
                .param("next", next).param("id", id).update();
        return created;
    }

    private static long monthsBetween(LocalDate start, LocalDate due) {
        return java.time.temporal.ChronoUnit.MONTHS.between(start.withDayOfMonth(1), due.withDayOfMonth(1));
    }

    // ------------------------------------------------------------------ lecture

    @Transactional(readOnly = true)
    public PageResponse<RetainerView> mine(Actor actor, RetainerStatus status, Pageable pageable) {
        if (actor.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Retainers belong to a brand and a creator");
        }
        String owner = actor.isBrand()
                ? "r.brand_id = (SELECT id FROM brands WHERE user_id = :user)"
                : "r.creator_id = (SELECT id FROM creators WHERE user_id = :user)";
        String where = " WHERE " + owner + (status == null ? "" : " AND r.status = :status");
        var count = jdbc.sql("SELECT count(*) FROM retainers r" + where).param("user", actor.userId());
        var list = jdbc.sql(SELECT + where + " ORDER BY r.created_at DESC, r.id LIMIT :limit OFFSET :offset").param("user", actor.userId());
        if (status != null) {
            count.param("status", status.name());
            list.param("status", status.name());
        }
        long total = count.query(Long.class).single();
        List<RetainerView> content = list.param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query(RetainerService::map).list().stream().map(this::withCycles).toList();
        int pages = (int) Math.ceil(total / (double) pageable.getPageSize());
        return new PageResponse<>(content, pageable.getPageNumber(), pageable.getPageSize(), total, pages);
    }

    /** Un engagement : sa marque ou son créateur ; 404 pour un tiers. */
    @Transactional(readOnly = true)
    public RetainerView get(Actor actor, UUID id) {
        RetainerView v = view(id);
        boolean brand = actor.isBrand() && brandUserId(v.brandId()).equals(actor.userId());
        boolean creator = actor.isCreator() && creatorUserId(v.creatorId()).equals(actor.userId());
        if (!brand && !creator) {
            throw new ResourceNotFoundException("retainer", id);
        }
        return v;
    }

    // ------------------------------------------------------------------ interne

    private record Row(UUID id, UUID brandId, UUID creatorId, String title, BigDecimal amount, Integer deliveryDays,
                       LocalDate startDate, LocalDate endDate, RetainerStatus status, LocalDate nextCycleOn) {
    }

    private Row locked(UUID id) {
        return jdbc.sql("""
                        SELECT id, brand_id, creator_id, title, monthly_amount, delivery_days, start_date, end_date, status, next_cycle_on
                        FROM retainers WHERE id = :id FOR UPDATE""").param("id", id)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("brand_id", UUID.class),
                        rs.getObject("creator_id", UUID.class), rs.getString("title"), rs.getBigDecimal("monthly_amount"),
                        (Integer) rs.getObject("delivery_days"), rs.getObject("start_date", LocalDate.class),
                        rs.getObject("end_date", LocalDate.class), RetainerStatus.valueOf(rs.getString("status")),
                        rs.getObject("next_cycle_on", LocalDate.class))).optional()
                .orElseThrow(() -> new ResourceNotFoundException("retainer", id));
    }

    private static final String SELECT = """
            SELECT r.id, r.brand_id, b.company_name, r.creator_id, c.display_name, r.title, r.description, r.monthly_amount,
                   r.currency, r.delivery_days, r.start_date, r.end_date, r.status, r.next_cycle_on, r.ended_reason, r.created_at
            FROM retainers r JOIN brands b ON b.id = r.brand_id JOIN creators c ON c.id = r.creator_id""";

    private static RetainerView map(ResultSet rs, int row) throws SQLException {
        return new RetainerView(rs.getObject("id", UUID.class), rs.getObject("brand_id", UUID.class),
                rs.getString("company_name"), rs.getObject("creator_id", UUID.class), rs.getString("display_name"),
                rs.getString("title"), rs.getString("description"), rs.getBigDecimal("monthly_amount"),
                rs.getString("currency").trim(), (Integer) rs.getObject("delivery_days"),
                rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class),
                RetainerStatus.valueOf(rs.getString("status")), rs.getObject("next_cycle_on", LocalDate.class),
                rs.getString("ended_reason"), rs.getTimestamp("created_at").toInstant(), List.of());
    }

    private RetainerView view(UUID id) {
        RetainerView v = jdbc.sql(SELECT + " WHERE r.id = :id").param("id", id).query(RetainerService::map).optional()
                .orElseThrow(() -> new ResourceNotFoundException("retainer", id));
        return withCycles(v);
    }

    private RetainerView withCycles(RetainerView v) {
        List<RetainerCycleView> cycles = jdbc.sql("SELECT period_month, booking_id FROM retainer_cycles WHERE retainer_id = :id ORDER BY period_month DESC")
                .param("id", v.id()).query((rs, i) -> new RetainerCycleView(rs.getObject("period_month", LocalDate.class),
                        rs.getObject("booking_id", UUID.class))).list();
        return new RetainerView(v.id(), v.brandId(), v.brandName(), v.creatorId(), v.creatorName(), v.title(),
                v.description(), v.monthlyAmount(), v.currency(), v.deliveryDays(), v.startDate(), v.endDate(), v.status(),
                v.nextCycleOn(), v.endedReason(), v.createdAt(), cycles);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    private UUID brandIdOf(UUID userId) {
        return jdbc.sql("SELECT id FROM brands WHERE user_id = :u").param("u", userId).query(UUID.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("brand profile", userId));
    }

    private UUID brandUserId(UUID brandId) {
        return jdbc.sql("SELECT user_id FROM brands WHERE id = :id").param("id", brandId).query(UUID.class).single();
    }

    private UUID creatorUserId(UUID creatorId) {
        return jdbc.sql("SELECT user_id FROM creators WHERE id = :id").param("id", creatorId).query(UUID.class).single();
    }

    private static void requireBrand(Actor actor) {
        if (!actor.isBrand()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only a brand can do this");
        }
    }

    private static void requireCreator(Actor actor) {
        if (!actor.isCreator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Only the creator can answer a retainer");
        }
    }

    private void requireCreatorOf(Actor actor, Row r) {
        if (!creatorUserId(r.creatorId()).equals(actor.userId())) {
            throw new ResourceNotFoundException("retainer", r.id());
        }
    }

    private static void requireStatus(Row r, RetainerStatus expected) {
        if (r.status() != expected) {
            throw new ConflictException("RETAINER_NOT_PROPOSED", "This retainer is " + r.status());
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
