package com.yougc.scheduler;

import com.yougc.service.OfferService;
import com.yougc.service.UgcDeliveryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tâches des campagnes UGC : envoi des offres en file (cadence {@code bulk_offers_per_minute}), expiration des offres
 * sans réponse (remplacement), approbation automatique des contenus et rappels d'échéance.
 */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class UgcJobs {

    private static final Logger log = LoggerFactory.getLogger(UgcJobs.class);

    private final OfferService offers;
    private final UgcDeliveryService deliveries;

    public UgcJobs(OfferService offers, UgcDeliveryService deliveries) {
        this.offers = offers;
        this.deliveries = deliveries;
    }

    @SchedulerLock(name = "ugcOffers", lockAtMostFor = "PT2M", lockAtLeastFor = "PT20S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.ugc-offers-ms:60000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void dispatchOffers() {
        offers.dispatchQueued();
    }

    @SchedulerLock(name = "ugcOfferExpiry", lockAtMostFor = "PT10M", lockAtLeastFor = "PT2M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.ugc-offer-expiry-ms:600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void expireOffers() {
        int n = offers.expireOffers();
        if (n > 0) {
            log.info("Expired {} campaign offer(s)", n);
        }
    }

    @SchedulerLock(name = "ugcAutoApprove", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.ugc-auto-approve-ms:3600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void autoApprove() {
        int n = deliveries.autoApproveDue();
        if (n > 0) {
            log.info("Auto-approved {} campaign content(s) left without answer", n);
        }
    }

    @SchedulerLock(name = "ugcReminders", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5M")
    @Scheduled(fixedDelayString = "${yougc.scheduling.ugc-reminder-ms:1800000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void remind() {
        int n = deliveries.sendDeadlineReminders();
        if (n > 0) {
            log.info("Sent {} campaign deadline reminder(s)", n);
        }
    }
}
