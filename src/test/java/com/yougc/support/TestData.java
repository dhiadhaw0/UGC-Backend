package com.yougc.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Fabrique de données de test insérées directement en SQL (beaucoup plus rapide que l'inscription par l'API). */
public class TestData {

    private final JdbcTemplate jdbc;

    public TestData(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Un créateur prêt à l'emploi ; retourne l'id du profil créateur. */
    public UUID creator(String role, String tier, String location, double rateMin, double rateMax, double rating,
                        int ratingCount, boolean available, boolean verified) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        UUID userId = jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, user_type, first_name, email_verified)
                VALUES (?, 'x', 'CREATOR', 'Fixture', TRUE) RETURNING id""", UUID.class, "fx-" + suffix + "@test.yougc.com");
        return jdbc.queryForObject("""
                INSERT INTO creators (user_id, display_name, username, primary_role, location, country, budget_tier,
                                      rate_min, rate_max, is_available, verification_status, rating_avg, rating_count)
                VALUES (?, ?, ?, ?, ?, 'FR', ?, ?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class,
                userId, "Fixture " + role + " " + suffix, "fx_" + suffix, role, location, tier,
                BigDecimal.valueOf(rateMin), BigDecimal.valueOf(rateMax), available,
                verified ? "VERIFIED" : "PENDING", BigDecimal.valueOf(rating), ratingCount);
    }

    public UUID verified(String role, String tier, String location, double rate, double rating) {
        return creator(role, tier, location, rate, rate + 50, rating, 5, true, true);
    }

    public UUID userIdOf(UUID creatorId) {
        return jdbc.queryForObject("SELECT user_id FROM creators WHERE id = ?", UUID.class, creatorId);
    }

    public void block(UUID creatorId, LocalDate from, LocalDate to) {
        jdbc.update("INSERT INTO creator_availability (creator_id, start_date, end_date, kind) VALUES (?, ?, ?, 'BLOCKED')",
                creatorId, from, to);
    }

    /** Repart d'une table de créateurs vide : les créateurs existants (autres tests) sont masqués. */
    public void clearCreators() {
        jdbc.update("UPDATE creators SET deleted_at = now() WHERE deleted_at IS NULL");
    }
}
