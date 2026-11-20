package com.yougc.scheduler;

import com.yougc.service.FileService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Analyse antivirus des fichiers déposés (toutes les 10 s) ; un seul nœud à la fois grâce au verrou ShedLock. */
@Component
@ConditionalOnProperty(name = "yougc.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class FileScanJob {

    private final FileService files;

    public FileScanJob(FileService files) {
        this.files = files;
    }

    @SchedulerLock(name = "fileScan", lockAtMostFor = "PT30M", lockAtLeastFor = "PT2S")
    @Scheduled(fixedDelayString = "${yougc.scheduling.file-scan-ms:10000}", initialDelayString = "${yougc.scheduling.file-scan-initial-delay-ms:15000}")
    public void run() {
        files.scanPending();
    }
}
