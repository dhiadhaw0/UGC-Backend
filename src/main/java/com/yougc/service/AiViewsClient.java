package com.yougc.service;

import com.yougc.config.AiProperties;
import com.yougc.dto.AiDtos.CreatorFeatures;
import com.yougc.dto.AiDtos.ScoreContext;
import com.yougc.dto.AiDtos.ViewsBatchRequest;
import com.yougc.dto.AiDtos.ViewsBatchResponse;
import com.yougc.dto.AiDtos.ViewsEstimate;
import com.yougc.exception.AiUnavailableException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Adaptateur du {@code POST /v1/predict/views/batch} : une prévision de vues par créateur, vérifiée avant usage (identifiants
 * exacts, vues positives, intervalle cohérent). Une réponse incohérente est traitée comme une panne.
 */
@Service
public class AiViewsClient {

    private final AiHttpClient http;
    private final AiProperties props;

    public AiViewsClient(AiHttpClient http, AiProperties props) {
        this.http = http;
        this.props = props;
    }

    public ViewsBatchResponse predict(ScoreContext context, List<CreatorFeatures> creators) {
        if (creators.size() > props.batchSize()) {
            throw new IllegalArgumentException("At most " + props.batchSize() + " creators per call");
        }
        return http.post("ai-views", "/v1/predict/views/batch", new ViewsBatchRequest(context, creators), ViewsBatchResponse.class,
                Duration.ofMillis(props.timeoutMs()), response -> verify(creators, response));
    }

    private static void verify(List<CreatorFeatures> asked, ViewsBatchResponse response) {
        if (response == null || response.views() == null || response.modelVersion() == null || response.modelVersion().isBlank()) {
            throw new AiUnavailableException("The AI service sent an incomplete views answer");
        }
        Set<String> expected = new HashSet<>();
        asked.forEach(c -> expected.add(c.id()));
        Set<String> seen = new HashSet<>();
        for (ViewsEstimate e : response.views()) {
            boolean valid = e != null && e.id() != null && expected.contains(e.id()) && seen.add(e.id())
                    && e.views() >= 0 && e.low() >= 0 && e.low() <= e.views() && e.views() <= e.high();
            if (!valid) {
                throw new AiUnavailableException("The AI service sent an inconsistent views answer");
            }
        }
        if (seen.size() != expected.size()) {
            throw new AiUnavailableException("The AI service did not predict every creator");
        }
    }
}
