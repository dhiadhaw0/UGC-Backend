package com.yougc.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Contrôle du grand livre : la somme des écritures de chaque paiement doit rester nulle. Les écritures sont posées
 * par une transaction qui vérifie déjà l'équilibre ; ce contrôle périodique attrape ce qu'une erreur de code, une
 * intervention SQL manuelle ou une migration auraient pu casser. Le nombre de paiements déséquilibrés est exposé
 * en métrique ({@code yougc.ledger.unbalanced.payments}) et chaque constat est journalisé en ERROR (alerte).
 */
@Service
public class LedgerAuditService {

    private static final Logger log = LoggerFactory.getLogger(LedgerAuditService.class);

    private final JdbcClient jdbc;
    private final AtomicInteger unbalanced = new AtomicInteger();

    public LedgerAuditService(JdbcClient jdbc, MeterRegistry metrics) {
        this.jdbc = jdbc;
        metrics.gauge("yougc.ledger.unbalanced.payments", unbalanced);
    }

    /** @return les paiements dont les écritures ne s'annulent pas */
    @Transactional(readOnly = true)
    public List<UUID> audit() {
        List<UUID> bad = jdbc.sql("""
                        SELECT payment_id FROM ledger_entries
                         GROUP BY payment_id
                        HAVING SUM(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0
                         ORDER BY payment_id
                        """)
                .query((rs, i) -> rs.getObject("payment_id", UUID.class)).list();
        unbalanced.set(bad.size());
        if (!bad.isEmpty()) {
            log.error("ALERT ledger unbalanced for {} payment(s): {}", bad.size(), bad);
        }
        return bad;
    }
}
