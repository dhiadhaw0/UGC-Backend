package com.yougc.scheduler;

import com.yougc.service.RetainerService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Crée les réservations mensuelles des engagements actifs (une par mois échu). Un engagement qui échoue (créateur non
 * payable, par exemple) n'empêche pas les autres ; il sera retenté au prochain passage.
 */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class RetainerCycleJob {

    private static final Logger log = LoggerFactory.getLogger(RetainerCycleJob.class);
    private static final int BATCH = 100;

    private final RetainerService retainers;

    public RetainerCycleJob(RetainerService retainers) {
        this.retainers = retainers;
    }

    @SchedulerLock(name = "retainerCycles", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.retainer-cycle-ms:3600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int created = 0;
        for (UUID id : retainers.dueIds(BATCH)) {
            try {
                created += retainers.generateDue(id);
            } catch (RuntimeException e) {
                log.warn("Could not create the monthly booking of retainer {}: {}", id, e.toString());
            }
        }
        if (created > 0) {
            log.info("Created {} monthly retainer booking(s)", created);
        }
    }
}
