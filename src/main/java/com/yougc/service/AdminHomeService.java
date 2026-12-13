package com.yougc.service;

import com.yougc.dto.AdminHomeDtos.AdminHomeAlerts;
import com.yougc.dto.AdminHomeDtos.AdminHomeCheck;
import com.yougc.dto.AdminHomeDtos.AdminHomeDocuments;
import com.yougc.dto.AdminHomeDtos.AdminHomeFinance;
import com.yougc.dto.AdminHomeDtos.AdminHomeGrowth;
import com.yougc.dto.AdminHomeDtos.AdminHomeModeration;
import com.yougc.dto.AdminHomeDtos.AdminHomeReconciliation;
import com.yougc.dto.AdminHomeDtos.AdminHomeSignupDay;
import com.yougc.dto.AdminHomeDtos.AdminHomeSupport;
import com.yougc.dto.AdminHomeDtos.AdminHomeTopBrand;
import com.yougc.dto.AdminHomeDtos.AdminHomeTopCreator;
import com.yougc.dto.AdminHomeDtos.AdminHomeView;
import com.yougc.dto.AdminHomeDtos.AdminHomeVolumeDay;
import com.yougc.dto.AdminHomeDtos.AdminHomeVolumeSeries;
import com.yougc.dto.PerformanceDtos.PerformanceMoney;
import com.yougc.enums.AdminRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Accueil de l'administrateur, adapté à son rôle. Lecture seule : aucune écriture, aucun montant créé ni déplacé, et rien
 * n'est additionné entre deux devises. Le rôle est relu en base à chaque appel ({@link AdminRoles}) et seuls les blocs de ce
 * rôle sont calculés : un rôle ne reçoit jamais les chiffres d'un autre.
 *
 * <p>Le rapprochement est <b>interne</b> : il recoupe le grand livre, les parts en séquestre et les retraits entre eux. Il ne
 * se compare pas au prestataire de paiement (aucun relevé externe n'est importé).
 */
@Service
public class AdminHomeService {

    /** Litige ouvert depuis plus longtemps : à traiter en priorité. */
    static final long DISPUTE_ALERT_HOURS = 48;
    /** Un fichier en attente d'analyse depuis plus longtemps que cela signale un antivirus à l'arrêt. */
    static final long SCAN_STUCK_MINUTES = 10;
    /** Fenêtre des courbes et des classements. */
    static final int WINDOW_DAYS = 30;
    static final int TOP_SIZE = 5;

    private final JdbcClient jdbc;
    private final AdminRoles roles;
    private final LedgerAuditService ledgerAudit;
    private final Clock clock;

    public AdminHomeService(JdbcClient jdbc, AdminRoles roles, LedgerAuditService ledgerAudit, Clock clock) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.ledgerAudit = ledgerAudit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminHomeView of(UUID adminId) {
        AdminRole role = roles.roleOf(adminId);
        if (role == null) {
            throw new AccessDeniedException("Not an administrator");
        }
        Instant now = clock.instant();
        return new AdminHomeView(role,
                role == AdminRole.SUPER ? alerts(now) : null,
                role == AdminRole.FINANCE ? finance(now) : null,
                role == AdminRole.MODERATION ? moderation(now) : null,
                role == AdminRole.SUPPORT ? support(now) : null,
                growth(now));
    }

    // ------------------------------------------------------------------ SUPER

    private AdminHomeAlerts alerts(Instant now) {
        return new AdminHomeAlerts(
                count("SELECT count(*) FROM withdrawal_requests WHERE status = 'REQUESTED'"),
                count("SELECT count(*) FROM disputes WHERE status IN ('OPEN', 'UNDER_REVIEW') AND deleted_at IS NULL"
                        + " AND created_at < :before", "before", Timestamp.from(now.minus(DISPUTE_ALERT_HOURS, ChronoUnit.HOURS))),
                count("SELECT count(*) FROM files WHERE scan_status = 'PENDING' AND deleted_at IS NULL AND created_at < :before",
                        "before", Timestamp.from(now.minus(SCAN_STUCK_MINUTES, ChronoUnit.MINUTES))),
                count("SELECT count(*) FROM files WHERE scan_status = 'ERROR' AND deleted_at IS NULL"),
                ledgerAudit.audit().size());
    }

    // ---------------------------------------------------------------- FINANCE

    private AdminHomeFinance finance(Instant now) {
        Instant monthStart = now.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant since = now.minus(WINDOW_DAYS, ChronoUnit.DAYS);
        return new AdminHomeFinance(
                money("""
                        SELECT p.currency AS currency, SUM(s.amount) AS amount FROM payment_splits s
                          JOIN payments p ON p.id = s.payment_id
                         WHERE s.status = 'PENDING' GROUP BY p.currency ORDER BY p.currency"""),
                count("SELECT count(*) FROM withdrawal_requests WHERE status = 'REQUESTED'"),
                money("SELECT currency, SUM(amount) AS amount FROM withdrawal_requests WHERE status = 'REQUESTED'"
                        + " GROUP BY currency ORDER BY currency"),
                new AdminHomeDocuments(
                        documents("COMMISSION_INVOICE", monthStart),
                        documents("PAYOUT_STATEMENT", monthStart),
                        documents("WITHHOLDING_CERTIFICATE", monthStart)),
                count("SELECT count(*) FROM refunds WHERE status <> 'FAILED' AND deleted_at IS NULL AND created_at >= :since",
                        "since", Timestamp.from(since)),
                money("SELECT currency, SUM(amount) AS amount FROM refunds WHERE status <> 'FAILED' AND deleted_at IS NULL"
                        + " AND created_at >= :since GROUP BY currency ORDER BY currency", "since", Timestamp.from(since)),
                reconciliation(null, null));
    }

    private long documents(String kind, Instant from) {
        return count("SELECT count(*) FROM invoices WHERE kind = :kind AND issued_at >= :from",
                "kind", kind, "from", Timestamp.from(from));
    }

    /**
     * Contrôles de cohérence. {@code paymentId} et {@code creatorId} bornent le calcul à un paiement / un créateur (tests : la
     * base est partagée) ; {@code null} = tout.
     */
    AdminHomeReconciliation reconciliation(UUID paymentId, UUID creatorId) {
        List<AdminHomeCheck> checks = new ArrayList<>();

        long unbalanced = jdbc.sql("""
                        SELECT count(*) FROM (
                            SELECT payment_id FROM ledger_entries
                             WHERE (CAST(:payment AS uuid) IS NULL OR payment_id = CAST(:payment AS uuid))
                             GROUP BY payment_id
                            HAVING SUM(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0) t""")
                .param("payment", paymentId).query(Long.class).single();
        checks.add(new AdminHomeCheck("LEDGER_BALANCED", unbalanced == 0, unbalanced, null));

        // Le compte de séquestre (débiteur tant que l'argent est retenu) doit valoir les parts encore en attente.
        Map<String, BigDecimal> held = byCurrency("""
                SELECT p.currency AS currency, SUM(CASE l.direction WHEN 'DEBIT' THEN l.amount ELSE -l.amount END) AS amount
                  FROM ledger_entries l JOIN payments p ON p.id = l.payment_id
                 WHERE l.account = 'ESCROW' AND (CAST(:payment AS uuid) IS NULL OR l.payment_id = CAST(:payment AS uuid))
                 GROUP BY p.currency""", paymentId);
        Map<String, BigDecimal> pending = byCurrency("""
                SELECT p.currency AS currency, SUM(s.amount) AS amount
                  FROM payment_splits s JOIN payments p ON p.id = s.payment_id
                 WHERE s.status = 'PENDING' AND (CAST(:payment AS uuid) IS NULL OR s.payment_id = CAST(:payment AS uuid))
                 GROUP BY p.currency""", paymentId);
        List<PerformanceMoney> gaps = new ArrayList<>();
        Map<String, BigDecimal> all = new LinkedHashMap<>(held);
        pending.keySet().forEach(c -> all.putIfAbsent(c, BigDecimal.ZERO));
        all.keySet().stream().sorted().forEach(currency -> {
            BigDecimal gap = held.getOrDefault(currency, BigDecimal.ZERO).subtract(pending.getOrDefault(currency, BigDecimal.ZERO));
            if (gap.signum() != 0) {
                gaps.add(new PerformanceMoney(currency, gap));
            }
        });
        checks.add(new AdminHomeCheck("ESCROW_MATCHES_SPLITS", gaps.isEmpty(), gaps.size(), gaps.isEmpty() ? null : gaps));

        // Un retrait demandé ou payé a retenu son montant au portefeuille ; un retrait refusé ou annulé l'a rendu.
        long withdrawals = jdbc.sql("""
                        SELECT count(*) FROM withdrawal_requests w
                         WHERE (CAST(:creator AS uuid) IS NULL OR w.creator_id = CAST(:creator AS uuid))
                           AND ((NOT EXISTS (SELECT 1 FROM wallet_entries e WHERE e.withdrawal_id = w.id
                                              AND e.kind = 'WITHDRAWAL_HOLD' AND e.amount = -w.amount))
                             OR (w.status IN ('REJECTED', 'CANCELLED') AND NOT EXISTS (SELECT 1 FROM wallet_entries e
                                              WHERE e.withdrawal_id = w.id AND e.kind = 'WITHDRAWAL_RETURN' AND e.amount = w.amount)))""")
                .param("creator", creatorId).query(Long.class).single();
        checks.add(new AdminHomeCheck("WITHDRAWALS_HELD", withdrawals == 0, withdrawals, null));

        return new AdminHomeReconciliation(checks.stream().allMatch(AdminHomeCheck::ok), checks);
    }

    private Map<String, BigDecimal> byCurrency(String sql, UUID paymentId) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        jdbc.sql(sql).param("payment", paymentId).query((rs, i) -> {
            out.put(rs.getString("currency"), rs.getBigDecimal("amount"));
            return null;
        }).list();
        return out;
    }

    // ------------------------------------------------------------- MODERATION

    private AdminHomeModeration moderation(Instant now) {
        return new AdminHomeModeration(
                count("SELECT count(*) FROM creators WHERE verification_status = 'PENDING' AND deleted_at IS NULL"),
                count("SELECT count(*) FROM content_reports WHERE status = 'OPEN'"),
                count("SELECT count(DISTINCT user_id) FROM user_status_history WHERE to_status = 'SUSPENDED' AND created_at >= :since",
                        "since", Timestamp.from(now.minus(7, ChronoUnit.DAYS))),
                count("SELECT count(*) FROM disputes WHERE status IN ('OPEN', 'UNDER_REVIEW') AND deleted_at IS NULL"));
    }

    // ---------------------------------------------------------------- SUPPORT

    private AdminHomeSupport support(Instant now) {
        long waiting = count("SELECT count(*) FROM support_tickets WHERE status = 'OPEN' AND deleted_at IS NULL");
        long mediations = count("SELECT count(*) FROM support_tickets WHERE category = 'MEDIATION' AND status <> 'CLOSED' AND deleted_at IS NULL");
        record Avg(Double hours, long samples) {
        }
        Avg avg = jdbc.sql("""
                        SELECT avg(extract(epoch FROM (m.first_at - t.created_at)) / 3600.0) AS hours, count(*) AS samples
                          FROM support_tickets t
                          JOIN LATERAL (SELECT min(created_at) AS first_at FROM support_messages
                                         WHERE ticket_id = t.id AND staff AND deleted_at IS NULL) m ON m.first_at IS NOT NULL
                         WHERE t.deleted_at IS NULL AND t.created_at >= :since""")
                .param("since", Timestamp.from(now.minus(WINDOW_DAYS, ChronoUnit.DAYS)))
                .query((rs, i) -> new Avg(rs.getObject("hours", BigDecimal.class) == null ? null
                        : rs.getBigDecimal("hours").setScale(1, RoundingMode.HALF_UP).doubleValue(), rs.getLong("samples")))
                .single();
        return new AdminHomeSupport(waiting, mediations, avg.samples() == 0 ? null : avg.hours(), avg.samples());
    }

    // ----------------------------------------------------------------- GROWTH

    private AdminHomeGrowth growth(Instant now) {
        LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate first = today.minusDays(WINDOW_DAYS - 1L);
        Instant from = first.atStartOfDay().toInstant(ZoneOffset.UTC);

        Map<LocalDate, long[]> signups = new LinkedHashMap<>();
        for (LocalDate d = first; !d.isAfter(today); d = d.plusDays(1)) {
            signups.put(d, new long[2]);
        }
        jdbc.sql("""
                        SELECT (created_at AT TIME ZONE 'UTC')::date AS d, user_type, count(*) AS n FROM users
                         WHERE deleted_at IS NULL AND user_type IN ('BRAND', 'CREATOR') AND created_at >= :from
                         GROUP BY 1, 2""")
                .param("from", Timestamp.from(from))
                .query((rs, i) -> {
                    long[] row = signups.get(rs.getObject("d", LocalDate.class));
                    if (row != null) {
                        row["BRAND".equals(rs.getString("user_type")) ? 0 : 1] = rs.getLong("n");
                    }
                    return null;
                }).list();
        List<AdminHomeSignupDay> signupDays = signups.entrySet().stream()
                .map(e -> new AdminHomeSignupDay(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();

        Map<String, Map<LocalDate, AdminHomeVolumeDay>> volumes = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT currency, (paid_at AT TIME ZONE 'UTC')::date AS d, SUM(amount) AS amount, count(*) AS n FROM payments
                         WHERE deleted_at IS NULL AND status <> 'FAILED' AND paid_at IS NOT NULL AND paid_at >= :from
                         GROUP BY 1, 2 ORDER BY 1, 2""")
                .param("from", Timestamp.from(from))
                .query((rs, i) -> {
                    LocalDate d = rs.getObject("d", LocalDate.class);
                    volumes.computeIfAbsent(rs.getString("currency"), c -> new LinkedHashMap<>())
                            .put(d, new AdminHomeVolumeDay(d, rs.getBigDecimal("amount"), rs.getLong("n")));
                    return null;
                }).list();
        List<AdminHomeVolumeSeries> series = new ArrayList<>();
        volumes.forEach((currency, byDay) -> {
            List<AdminHomeVolumeDay> days = new ArrayList<>();
            for (LocalDate d = first; !d.isAfter(today); d = d.plusDays(1)) {
                days.add(byDay.getOrDefault(d, new AdminHomeVolumeDay(d, BigDecimal.ZERO, 0)));
            }
            series.add(new AdminHomeVolumeSeries(currency, days));
        });

        return new AdminHomeGrowth(signupDays, series, topBrands(from), topCreators(from));
    }

    private List<AdminHomeTopBrand> topBrands(Instant from) {
        record Row(UUID id, String name, long payments) {
        }
        List<Row> top = jdbc.sql("""
                        SELECT b.id, b.company_name, count(*) AS n FROM payments p JOIN brands b ON b.id = p.brand_id
                         WHERE p.deleted_at IS NULL AND p.status <> 'FAILED' AND p.paid_at IS NOT NULL AND p.paid_at >= :from
                         GROUP BY b.id, b.company_name ORDER BY n DESC, b.id LIMIT :limit""")
                .param("from", Timestamp.from(from)).param("limit", TOP_SIZE)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("company_name"), rs.getLong("n"))).list();
        List<AdminHomeTopBrand> out = new ArrayList<>();
        for (Row row : top) {
            List<PerformanceMoney> volume = money("""
                    SELECT currency, SUM(amount) AS amount FROM payments
                     WHERE brand_id = :brand AND deleted_at IS NULL AND status <> 'FAILED' AND paid_at IS NOT NULL AND paid_at >= :from
                     GROUP BY currency ORDER BY currency""", "brand", row.id(), "from", Timestamp.from(from));
            out.add(new AdminHomeTopBrand(row.id(), row.name(), row.payments(), volume));
        }
        return out;
    }

    private List<AdminHomeTopCreator> topCreators(Instant from) {
        return jdbc.sql("""
                        SELECT c.id, c.display_name, c.rating_avg, c.rating_count, count(*) AS n FROM payment_splits s
                          JOIN creators c ON c.id = s.creator_id
                         WHERE s.status = 'RELEASED' AND s.deleted_at IS NULL AND s.released_at >= :from
                         GROUP BY c.id, c.display_name, c.rating_avg, c.rating_count ORDER BY n DESC, c.id LIMIT :limit""")
                .param("from", Timestamp.from(from)).param("limit", TOP_SIZE)
                .query((rs, i) -> new AdminHomeTopCreator(rs.getObject("id", UUID.class), rs.getString("display_name"),
                        rs.getLong("n"), rs.getBigDecimal("rating_avg"), rs.getInt("rating_count"))).list();
    }

    // ---------------------------------------------------------------- helpers

    private long count(String sql, Object... namedParams) {
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        for (int i = 0; i < namedParams.length; i += 2) {
            spec = spec.param((String) namedParams[i], namedParams[i + 1]);
        }
        return spec.query(Long.class).single();
    }

    private List<PerformanceMoney> money(String sql, Object... namedParams) {
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        for (int i = 0; i < namedParams.length; i += 2) {
            spec = spec.param((String) namedParams[i], namedParams[i + 1]);
        }
        return spec.query((rs, i) -> new PerformanceMoney(rs.getString("currency"), rs.getBigDecimal("amount"))).list();
    }
}
