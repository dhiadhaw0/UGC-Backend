package com.yougc.scheduler;

import com.yougc.service.RetentionService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Purge quotidienne des données dont la durée de conservation est dépassée. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class RetentionJob {

    private final RetentionService retention;

    public RetentionJob(RetentionService retention) {
        this.retention = retention;
    }

    @SchedulerLock(name = "retentionPurge", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1H")
    @Scheduled(fixedDelayString = "${yougc.scheduling.retention-ms:86400000}", initialDelayString = "${yougc.scheduling.retention-initial-delay-ms:300000}")
    public void run() {
        retention.purge();
    }
}
