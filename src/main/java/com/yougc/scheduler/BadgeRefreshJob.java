package com.yougc.scheduler;

import com.yougc.service.BadgeRefreshService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Recalcule chaque heure les badges utilisés par le filtre de recherche. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class BadgeRefreshJob {

    private static final Logger log = LoggerFactory.getLogger(BadgeRefreshJob.class);

    private final BadgeRefreshService badges;

    public BadgeRefreshJob(BadgeRefreshService badges) {
        this.badges = badges;
    }

    @SchedulerLock(name = "badgeRefresh", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.badge-refresh-ms:3600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int refreshed = badges.refreshAll();
        log.info("Refreshed the badges of {} creator(s)", refreshed);
    }
}
