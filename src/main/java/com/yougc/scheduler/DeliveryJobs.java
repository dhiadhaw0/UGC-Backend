package com.yougc.scheduler;

import com.yougc.service.DeliveryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Approbation automatique des livraisons sans réponse, et rappels d'échéance 48 h / 24 h avant la fin de la timeline. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class DeliveryJobs {

    private static final Logger log = LoggerFactory.getLogger(DeliveryJobs.class);

    private final DeliveryService deliveries;

    public DeliveryJobs(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @SchedulerLock(name = "deliveryAutoApprove", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.auto-approve-ms:3600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void autoApprove() {
        int n = deliveries.autoApproveDue();
        if (n > 0) {
            log.info("Auto-approved {} delivery(ies) left without answer", n);
        }
    }

    @SchedulerLock(name = "deliveryReminders", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.deadline-reminder-ms:1800000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void remind() {
        int n = deliveries.sendDeadlineReminders();
        if (n > 0) {
            log.info("Sent {} deadline reminder(s)", n);
        }
    }
}
