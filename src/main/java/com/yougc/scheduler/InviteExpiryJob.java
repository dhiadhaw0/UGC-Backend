package com.yougc.scheduler;

import com.yougc.service.BookingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Expire les invitations restées sans réponse (48 h par défaut, paramètre {@code invite_expiry_hours}) et
 * cherche un remplaçant. Désactivable : {@code yougc.scheduling.enabled=false} (tests).
 * NB : en déploiement multi-instances, ajouter un verrou distribué (ex. ShedLock) — voir phase 9.
 */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class InviteExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(InviteExpiryJob.class);

    private final BookingService bookings;

    public InviteExpiryJob(BookingService bookings) {
        this.bookings = bookings;
    }

    @SchedulerLock(name = "inviteExpiry", lockAtMostFor = "PT5M", lockAtLeastFor = "PT20S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.invite-expiry-ms:60000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int expired = bookings.expireInvites();
        if (expired > 0) {
            log.info("Expired {} unanswered invitation(s)", expired);
        }
    }
}
