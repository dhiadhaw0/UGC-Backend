package com.yougc.scheduler;

import com.yougc.service.InsightSyncService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Relevé automatique des statistiques des publications (toutes les 6 heures ; la fréquence par publication est un paramètre). */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class InsightSyncJob {

    private final InsightSyncService sync;

    public InsightSyncJob(InsightSyncService sync) {
        this.sync = sync;
    }

    @SchedulerLock(name = "insightSync", lockAtMostFor = "PT1H", lockAtLeastFor = "PT1M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.insight-sync-ms:21600000}", initialDelayString = "${yougc.scheduling.insight-sync-initial-delay-ms:600000}")
    public void run() {
        sync.syncAll();
    }
}
