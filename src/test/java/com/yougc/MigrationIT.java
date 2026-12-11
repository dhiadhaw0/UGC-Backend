package com.yougc;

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

    @Test
    void referenceDataIsLoadedAtStartup() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM production_types", Integer.class)).isEqualTo(14);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM campaign_sizes", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_ranges", Integer.class))
                .isEqualTo(com.yougc.enums.CreativeRole.values().length * 3); // chaque métier × 3 paliers
    }

    @Test
    void theProviderColumnsAreProtectedByCheckConstraints() {
        assertThat(jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conname IN "
                + "('payments_provider_check', 'creator_payout_accounts_provider_check')", String.class))
                .containsExactlyInAnyOrder("payments_provider_check", "creator_payout_accounts_provider_check");
    }

    @Test
    void enumColumnsAreProtectedByCheckConstraints() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO rate_ranges (role, budget_tier, min_rate, max_rate) VALUES ('WIZARD', 'STANDARD', 1, 2)"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO rate_ranges (role, budget_tier, min_rate, max_rate) VALUES ('MODEL', 'STANDARD', 500, 100)"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
