package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.exception.ApiException;
import com.yougc.util.TokenHasher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Idempotence des opérations sensibles (création de booking, paiement, remboursement) via l'en-tête
 * {@code Idempotency-Key}. La clé est réservée dans la MÊME transaction que l'opération :
 * <ul>
 *   <li>1re requête : l'opération s'exécute, sa réponse est mémorisée ; si elle échoue, la clé est libérée ;</li>
 *   <li>rejeu avec la même clé et la même requête : la réponse mémorisée est renvoyée, sans nouvel effet ;</li>
 *   <li>même clé avec une requête différente : 422 ;</li>
 *   <li>requêtes concurrentes : la 2e attend la fin de la 1re (verrou d'unicité PostgreSQL) puis rejoue sa réponse.</li>
 * </ul>
 */
@Service
public class IdempotencyService {

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public IdempotencyService(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Hash stable d'une requête (ses paramètres significatifs). */
    public static String hashOf(Object... parts) {
        StringBuilder sb = new StringBuilder();
        for (Object p : parts) {
            sb.append(p).append('|');
        }
        return TokenHasher.sha256Hex(sb.toString());
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public <T> T execute(UUID userId, String scope, String key, String requestHash, Class<T> type, Supplier<T> action) {
        if (key == null || key.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED",
                    "The Idempotency-Key header is required for this operation");
        }
        if (key.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_INVALID", "The Idempotency-Key is too long");
        }
        int inserted = jdbc.sql("""
                        INSERT INTO idempotency_keys (user_id, scope, idem_key, request_hash)
                        VALUES (:userId, :scope, :key, :hash)
                        ON CONFLICT (user_id, scope, idem_key) DO NOTHING""")
                .param("userId", userId).param("scope", scope).param("key", key).param("hash", requestHash)
                .update();
        if (inserted == 1) {
            T result = action.get();
            jdbc.sql("UPDATE idempotency_keys SET response_body = :body WHERE user_id = :userId AND scope = :scope AND idem_key = :key")
                    .param("body", write(result)).param("userId", userId).param("scope", scope).param("key", key)
                    .update();
            return result;
        }
        var existing = jdbc.sql("SELECT request_hash, response_body FROM idempotency_keys "
                        + "WHERE user_id = :userId AND scope = :scope AND idem_key = :key")
                .param("userId", userId).param("scope", scope).param("key", key)
                .query((rs, n) -> new String[]{rs.getString("request_hash"), rs.getString("response_body")})
                .single();
        if (!existing[0].equals(requestHash)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used with a different request");
        }
        if (existing[1] == null) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS",
                    "A request with this Idempotency-Key is still being processed");
        }
        return read(existing[1], type);
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize idempotent response", e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read stored idempotent response", e);
        }
    }
}
