package com.yougc.scheduler;

import com.yougc.service.QuoteService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Passe à {@code EXPIRED} les offres de devis dont la validité est dépassée et prévient la marque et le créateur.
 * Les lectures calculaient déjà ce statut : le job le rend définitif en base (liste, historique, notification).
 * Désactivable : {@code yougc.scheduling.enabled=false} (tests).
 */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class QuoteExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(QuoteExpiryJob.class);

    private final QuoteService quotes;

    public QuoteExpiryJob(QuoteService quotes) {
        this.quotes = quotes;
    }

    @SchedulerLock(name = "quoteExpiry", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.quote-expiry-ms:900000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int expired = quotes.expireOverdue();
        if (expired > 0) {
            log.info("Expired {} overdue quote offer(s)", expired);
        }
    }
}
