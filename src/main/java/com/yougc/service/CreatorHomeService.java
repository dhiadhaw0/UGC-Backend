package com.yougc.service;

import com.yougc.dto.CreatorHomeDtos.CreatorHomeView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Compléments de l'accueil d'un créateur : fréquentation de son profil (anonyme et seulement au-dessus d'un seuil) et délai
 * habituel de validation (médiane des validations récentes). Lecture seule.
 */
@Service
public class CreatorHomeService {

    /** En dessous, le nombre de marques n'est pas donné : une seule marque serait identifiable. */
    static final int MIN_VIEWS_SHOWN = 3;
    /** Nombre de validations récentes dont on prend la médiane, et minimum pour en tirer une estimation. */
    static final int SAMPLE_SIZE = 20;
    static final int MIN_SAMPLES = 5;

    private final JdbcClient jdbc;
    private final CreatorProfileService creators;
    private final Clock clock;

    public CreatorHomeService(JdbcClient jdbc, CreatorProfileService creators, Clock clock) {
        this.jdbc = jdbc;
        this.creators = creators;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CreatorHomeView of(UUID creatorUserId) {
        UUID creatorId = creators.creatorIdOf(creatorUserId);
        return new CreatorHomeView(profileViews(creatorId), estimatedValidationDays());
    }

    /** Marques différentes (une ligne par marque et créateur) dont la dernière consultation date de moins de 7 jours. */
    private Long profileViews(UUID creatorId) {
        Instant since = clock.instant().minus(7, ChronoUnit.DAYS);
        long brands = jdbc.sql("SELECT count(*) FROM creator_viewings WHERE creator_id = :creator AND deleted_at IS NULL AND viewed_at >= :since")
                .param("creator", creatorId).param("since", Timestamp.from(since)).query(Long.class).single();
        return brands < MIN_VIEWS_SHOWN ? null : brands;
    }

    private Integer estimatedValidationDays() {
        List<Long> seconds = jdbc.sql("""
                        SELECT extract(epoch FROM verified_at - created_at)::bigint FROM creators
                        WHERE verified_at IS NOT NULL AND deleted_at IS NULL
                        ORDER BY verified_at DESC, id LIMIT :limit""")
                .param("limit", SAMPLE_SIZE).query(Long.class).list().stream().sorted().toList();
        return medianDays(seconds);
    }

    /** Médiane en jours entiers (au moins 1) de délais en secondes, ou {@code null} sous {@link #MIN_SAMPLES} échantillons. */
    static Integer medianDays(List<Long> secondsSorted) {
        int n = secondsSorted.size();
        if (n < MIN_SAMPLES) {
            return null;
        }
        long median = n % 2 == 1 ? secondsSorted.get(n / 2) : (secondsSorted.get(n / 2 - 1) + secondsSorted.get(n / 2)) / 2;
        long days = (long) Math.ceil(Math.max(median, 0) / (double) Duration.ofDays(1).toSeconds());
        return (int) Math.max(1, days);
    }
}
