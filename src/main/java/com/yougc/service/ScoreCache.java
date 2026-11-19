package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.config.AiProperties;
import com.yougc.dto.AiDtos.CreatorScore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cache Redis des scores du service IA (1 h par défaut). La clé contient l'empreinte des données envoyées au modèle :
 * modifier la campagne ou le profil du créateur change la clé, donc l'ancien score n'est plus jamais servi.
 * Redis en panne = cache vide, jamais une erreur pour l'utilisateur.
 */
@Component
public class ScoreCache {

    private static final Logger log = LoggerFactory.getLogger(ScoreCache.class);
    static final String PREFIX = "brandfit:";

    /** Ce qu'on garde : le score et sa version de modèle. */
    public record Cached(String modelVersion, CreatorScore score) {
    }

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final AiProperties props;

    public ScoreCache(StringRedisTemplate redis, ObjectMapper mapper, AiProperties props) {
        this.redis = redis;
        this.mapper = mapper;
        this.props = props;
    }

    /** @return les entrées trouvées, par clé (les absentes et les illisibles sont omises) */
    public Map<String, Cached> getAll(List<String> keys) {
        Map<String, Cached> found = new HashMap<>();
        if (keys.isEmpty()) {
            return found;
        }
        try {
            List<String> values = redis.opsForValue().multiGet(keys);
            for (int i = 0; values != null && i < values.size(); i++) {
                if (values.get(i) != null) {
                    try {
                        found.put(keys.get(i), mapper.readValue(values.get(i), Cached.class));
                    } catch (JsonProcessingException e) {
                        log.warn("Ignoring an unreadable cached score ({})", keys.get(i));
                    }
                }
            }
        } catch (RuntimeException e) {
            log.warn("Redis is unavailable, scores are not served from the cache: {}", e.getMessage());
            found.clear();
        }
        return found;
    }

    public void putAll(Map<String, Cached> entries) {
        for (Map.Entry<String, Cached> e : entries.entrySet()) {
            try {
                redis.opsForValue().set(e.getKey(), mapper.writeValueAsString(e.getValue()), props.cacheTtl());
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException(ex);
            } catch (RuntimeException ex) {
                log.warn("Redis is unavailable, scores are not cached: {}", ex.getMessage());
                return;
            }
        }
    }
}
