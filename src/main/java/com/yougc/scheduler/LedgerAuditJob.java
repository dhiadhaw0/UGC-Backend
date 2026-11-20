package com.yougc.scheduler;

import com.yougc.service.LedgerAuditService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Vérifie toutes les 5 minutes que le grand livre est équilibré (métrique + alerte dans les logs). */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class LedgerAuditJob {

    private final LedgerAuditService audit;

    public LedgerAuditJob(LedgerAuditService audit) {
        this.audit = audit;
    }

    @SchedulerLock(name = "ledgerAudit", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.ledger-audit-ms:300000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        audit.audit();
    }
}
