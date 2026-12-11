package com.yougc.scheduler;

import com.yougc.service.ProjectService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Rappelle une fois les jalons et tâches dont l'échéance est demain ou dépassée. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ProjectReminderJob {

    private static final Logger log = LoggerFactory.getLogger(ProjectReminderJob.class);

    private final ProjectService project;

    public ProjectReminderJob(ProjectService project) {
        this.project = project;
    }

    @SchedulerLock(name = "projectReminders", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.project-reminder-ms:1800000}", initialDelayString = "${yougc.scheduling.initial-delay-ms:30000}")
    public void run() {
        int sent = project.sendDueReminders();
        if (sent > 0) {
            log.info("Sent {} project reminder(s)", sent);
        }
    }
}
