package com.yougc.scheduler;

import com.yougc.service.MeetingService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Rappelle une fois chaque invité d'un rendez-vous qui commence dans l'heure. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class MeetingReminderJob {

    private static final Logger log = LoggerFactory.getLogger(MeetingReminderJob.class);

    private final MeetingService meetings;

    public MeetingReminderJob(MeetingService meetings) {
        this.meetings = meetings;
    }

    @SchedulerLock(name = "meetingReminders", lockAtMostFor = "PT5M", lockAtLeastFor = "PT20S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.meeting-reminder-ms:300000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int sent = meetings.sendDueReminders();
        if (sent > 0) {
            log.info("Sent {} meeting reminder(s)", sent);
        }
    }
}
