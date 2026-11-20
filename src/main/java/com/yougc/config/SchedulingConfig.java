package com.yougc.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Verrou distribué des tâches planifiées : avec plusieurs instances du backend, chaque tâche ne s'exécute que sur une
 * seule à la fois (verrou en base, table {@code shedlock}, horloge de la base de données). {@code lockAtMostFor} libère
 * le verrou si l'instance qui le tient plante en cours de tâche ; chaque @Scheduled doit porter son @SchedulerLock
 * (vérifié par un test).
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class SchedulingConfig {

    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }
}
