package com.yougc.scheduler;

import com.yougc.service.SubscriptionService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Passe les périodes d'abonnement échues à {@code EXPIRED} et envoie les rappels de fin de période. Le taux de commission
 * n'en dépend pas : il compare toujours les dates.
 */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SubscriptionJob {

    private final SubscriptionService subscriptions;

    public SubscriptionJob(SubscriptionService subscriptions) {
        this.subscriptions = subscriptions;
    }

    @SchedulerLock(name = "subscriptionMaintenance", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.subscription-ms:3600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        subscriptions.runMaintenance();
    }
}
