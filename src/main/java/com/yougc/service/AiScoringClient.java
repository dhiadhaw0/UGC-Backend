package com.yougc.service;

import com.yougc.config.AiProperties;
import com.yougc.dto.AiDtos.CreatorFeatures;
import com.yougc.dto.AiDtos.CreatorScore;
import com.yougc.dto.AiDtos.ScoreContext;
import com.yougc.dto.AiDtos.ScoreRequest;
import com.yougc.dto.AiDtos.ScoreResponse;
import com.yougc.exception.AiUnavailableException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Adaptateur du {@code POST /v1/score} : lots de 200 créateurs au plus, réponse vérifiée avant usage. Une réponse
 * incohérente (identifiants manquants ou en trop, score hors [0, 1]) est traitée comme une panne : on ne fait
 * jamais confiance à un service externe pour fabriquer un classement.
 */
@Service
public class AiScoringClient {

    private final AiHttpClient http;
    private final AiProperties props;

    public AiScoringClient(AiHttpClient http, AiProperties props) {
        this.http = http;
        this.props = props;
    }

    public ScoreResponse score(ScoreContext context, List<CreatorFeatures> creators) {
        if (creators.size() > props.batchSize()) {
            throw new IllegalArgumentException("At most " + props.batchSize() + " creators per call");
        }
        return http.post("ai-score", "/v1/score", new ScoreRequest(context, creators), ScoreResponse.class,
                Duration.ofMillis(props.timeoutMs()), response -> verify(creators, response));
    }

    private static void verify(List<CreatorFeatures> asked, ScoreResponse response) {
        if (response == null || response.scores() == null || response.modelVersion() == null || response.modelVersion().isBlank()) {
            throw new AiUnavailableException("The AI service sent an incomplete scoring answer");
        }
        Set<String> expected = new HashSet<>();
        asked.forEach(c -> expected.add(c.id()));
        Set<String> seen = new HashSet<>();
        List<CreatorScore> scores = new ArrayList<>(response.scores());
        for (CreatorScore s : scores) {
            boolean valid = s != null && s.id() != null && expected.contains(s.id()) && seen.add(s.id())
                    && !Double.isNaN(s.score()) && s.score() >= 0.0 && s.score() <= 1.0 && s.components() != null;
            if (!valid) {
                throw new AiUnavailableException("The AI service sent an inconsistent scoring answer");
            }
        }
        if (seen.size() != expected.size()) {
            throw new AiUnavailableException("The AI service did not score every creator");
        }
    }
}
