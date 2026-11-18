package com.yougc.common;

import com.yougc.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Vérifie que Flyway a bien rejoué le schéma sur un vrai PostgreSQL 16. */
class MigrationIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void extensionsAreInstalled() {
        List<String> extensions = jdbc.queryForList("SELECT extname FROM pg_extension", String.class);

        assertThat(extensions).contains("pgcrypto", "citext", "pg_trgm");
    }

    @Test
    void firstMigrationIsApplied() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success", Integer.class);

        assertThat(applied).isEqualTo(1);
    }

    @Test
    void postgresIsVersion16() {
        String version = jdbc.queryForObject("SHOW server_version", String.class);

        assertThat(version).startsWith("16");
    }
}
