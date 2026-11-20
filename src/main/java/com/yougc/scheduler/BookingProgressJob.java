package com.yougc.scheduler;

import com.yougc.service.BookingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Passe en IN_PROGRESS les bookings confirmés dont la date de tournage est atteinte. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class BookingProgressJob {

    private static final Logger log = LoggerFactory.getLogger(BookingProgressJob.class);

    private final BookingService bookings;

    public BookingProgressJob(BookingService bookings) {
        this.bookings = bookings;
    }

    @SchedulerLock(name = "bookingProgress", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.booking-progress-ms:600000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int started = bookings.startDueBookings();
        if (started > 0) {
            log.info("Started {} booking(s) whose shoot date was reached", started);
        }
    }
}
