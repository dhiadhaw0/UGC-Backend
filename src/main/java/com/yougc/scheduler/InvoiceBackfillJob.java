package com.yougc.scheduler;

import com.yougc.service.InvoiceService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Émet les documents des parts libérées qui n'en ont pas (émission échouée, facturation activée après coup). */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class InvoiceBackfillJob {

    private static final Logger log = LoggerFactory.getLogger(InvoiceBackfillJob.class);
    private static final int BATCH = 100;

    private final InvoiceService invoices;

    public InvoiceBackfillJob(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @SchedulerLock(name = "invoiceBackfill", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.invoice-backfill-ms:1800000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int issued = 0;
        for (UUID splitId : invoices.missingSplitIds(BATCH)) {
            try {
                issued += invoices.issueForSplit(splitId);
            } catch (RuntimeException e) {
                log.warn("Could not issue the invoice documents of split {}: {}", splitId, e.toString());
            }
        }
        if (issued > 0) {
            log.info("Issued {} invoice document(s) that were missing", issued);
        }
    }
}
