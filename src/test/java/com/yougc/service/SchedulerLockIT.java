package com.yougc.service;

import com.yougc.support.AbstractIntegrationTest;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Verrou distribué des tâches planifiées (table shedlock, horloge de la base). */
class SchedulerLockIT extends AbstractIntegrationTest {

    @Autowired
    private LockProvider lockProvider;

    @Autowired
    private JdbcTemplate jdbc;

    private LockConfiguration config(String name, Duration atMost) {
        return new LockConfiguration(Instant.now(), name, atMost, Duration.ZERO);
    }

    @Test
    void onlyOneInstanceHoldsAJobLockAtATime() {
        String job = "test-job-" + UUID.randomUUID();
        Optional<SimpleLock> first = lockProvider.lock(config(job, Duration.ofMinutes(5)));
        assertThat(first).isPresent();
        // une 2e instance qui tente la même tâche pendant ce temps n'obtient rien
        assertThat(lockProvider.lock(config(job, Duration.ofMinutes(5)))).isEmpty();
        // une autre tâche n'est pas bloquée
        Optional<SimpleLock> other = lockProvider.lock(config(job + "-other", Duration.ofMinutes(5)));
        assertThat(other).isPresent();

        first.get().unlock();
        Optional<SimpleLock> again = lockProvider.lock(config(job, Duration.ofMinutes(5)));
        assertThat(again).isPresent(); // libérée : la tâche peut reprendre
        again.get().unlock();
        other.get().unlock();
    }

    @Test
    void aCrashedInstanceDoesNotBlockTheJobForever() throws Exception {
        String job = "test-crash-" + UUID.randomUUID();
        // l'instance prend le verrou pour 1 s (lockAtMostFor) puis « plante » sans le libérer
        assertThat(lockProvider.lock(config(job, Duration.ofSeconds(1)))).isPresent();
        assertThat(lockProvider.lock(config(job, Duration.ofSeconds(1)))).isEmpty();
        Thread.sleep(1500);
        Optional<SimpleLock> recovered = lockProvider.lock(config(job, Duration.ofMinutes(1)));
        assertThat(recovered).isPresent();
        recovered.get().unlock();
    }

    @Test
    void locksAreStoredInTheDatabaseSoAllInstancesSeeThem() {
        String job = "test-db-" + UUID.randomUUID();
        Optional<SimpleLock> lock = lockProvider.lock(config(job, Duration.ofMinutes(5)));
        assertThat(lock).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM shedlock WHERE name = ?", Integer.class, job)).isEqualTo(1);
        lock.get().unlock();
    }
}
