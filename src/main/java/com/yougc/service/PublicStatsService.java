package com.yougc.service;

import com.yougc.dto.TestimonialDtos.PublicStatsMoney;
import com.yougc.dto.TestimonialDtos.PublicStatsView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Chiffres de confiance de l'accueil public (sans connexion). Lecture seule, relue au plus toutes les cinq minutes
 * (point d'entrée public : on ne laisse pas un visiteur déclencher des agrégats à chaque appel).
 * <ul>
 *   <li>créateurs vérifiés : profils au statut {@code VERIFIED} ;</li>
 *   <li>projets livrés : réservations {@code COMPLETED} ;</li>
 *   <li>fonds sécurisés : montants des paiements de réservation ou de campagne qui sont passés par le séquestre
 *       (encaissés, en partie ou entièrement libérés), <b>par devise</b>, sans abonnement ni pourboire, sans remboursés.</li>
 * </ul>
 * Une valeur à zéro est omise : l'écran ne montre pas de chiffre vide.
 */
@Service
public class PublicStatsService {

    static final Duration TTL = Duration.ofMinutes(5);

    private final JdbcClient jdbc;
    private final Clock clock;

    private volatile Cached cached;

    public PublicStatsService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private record Cached(Instant at, PublicStatsView view) {
    }

    @Transactional(readOnly = true)
    public PublicStatsView stats() {
        Instant now = clock.instant();
        Cached c = cached;
        if (c != null && Duration.between(c.at(), now).compareTo(TTL) < 0) {
            return c.view();
        }
        PublicStatsView fresh = compute();
        cached = new Cached(now, fresh);
        return fresh;
    }

    /** Pour les tests : oublie la valeur gardée. */
    public void clearCache() {
        cached = null;
    }

    private PublicStatsView compute() {
        long creators = count("SELECT count(*) FROM creators WHERE verification_status = 'VERIFIED' AND deleted_at IS NULL");
        long projects = count("SELECT count(*) FROM bookings WHERE status = 'COMPLETED' AND deleted_at IS NULL");
        List<PublicStatsMoney> funds = jdbc.sql("""
                        SELECT currency, SUM(amount) AS amount FROM payments
                         WHERE deleted_at IS NULL AND subscription_id IS NULL AND gratuity_id IS NULL
                           AND status IN ('ESCROWED', 'PARTIALLY_RELEASED', 'RELEASED')
                         GROUP BY currency HAVING SUM(amount) > 0 ORDER BY currency""")
                .query((rs, i) -> new PublicStatsMoney(rs.getString("currency").trim(), rs.getBigDecimal("amount")))
                .list();
        return new PublicStatsView(creators > 0 ? creators : null, projects > 0 ? projects : null, funds);
    }

    private long count(String sql) {
        Long n = jdbc.sql(sql).query(Long.class).single();
        return n == null ? 0 : n;
    }
}
