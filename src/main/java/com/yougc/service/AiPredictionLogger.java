package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Journal des prédictions ({@code ai_prediction_logs}) : une ligne par score calculé (features, score, version du modèle,
 * source IA ou règles). Écrit dans sa propre transaction : la shortlist est en lecture seule, et une panne du journal
 * ne doit jamais empêcher de répondre (l'échec est journalisé, jamais propagé).
 */
@Service
public class AiPredictionLogger {

    private static final Logger log = LoggerFactory.getLogger(AiPredictionLogger.class);

    public record Entry(String kind, String source, String modelVersion, UUID campaignId, UUID creatorId, Object features,
                        Double score, Integer latencyMs) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final TransactionTemplate independentTx;

    public AiPredictionLogger(JdbcTemplate jdbc, ObjectMapper mapper, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.independentTx = new TransactionTemplate(txManager);
        this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void log(List<Entry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        try {
            List<Object[]> rows = new ArrayList<>();
            for (Entry e : entries) {
                rows.add(new Object[]{e.kind(), e.source(), e.modelVersion(), e.campaignId(), e.creatorId(),
                        mapper.writeValueAsString(e.features()), e.score(), e.latencyMs()});
            }
            independentTx.executeWithoutResult(status -> jdbc.batchUpdate(
                    "INSERT INTO ai_prediction_logs (kind, source, model_version, campaign_id, creator_id, features, score, latency_ms) "
                            + "VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)", rows));
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("Could not write the AI prediction log ({} entries): {}", entries.size(), e.getMessage());
        }
    }
}
