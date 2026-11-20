package com.yougc.service;

import com.yougc.config.AiProperties;
import com.yougc.dto.AiDtos.OptimizeCandidate;
import com.yougc.dto.AiDtos.OptimizeRequest;
import com.yougc.dto.AiDtos.OptimizeResponse;
import com.yougc.exception.AiUnavailableException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * Adaptateur du {@code POST /v1/shortlist/optimize} (choix d'une équipe sous contraintes). La réponse est RE-VÉRIFIÉE ici :
 * créateurs demandés uniquement, sans doublon, au plus {@code count}, budget respecté. Un service externe ne décide jamais
 * seul d'une dépense : toute réponse qui viole une contrainte est traitée comme une panne et le repli s'applique.
 */
@Service
public class AiOptimizeClient {

    private static final double EPSILON = 0.005; // un demi-centime d'arrondi flottant

    private final AiHttpClient http;
    private final AiProperties props;

    public AiOptimizeClient(AiHttpClient http, AiProperties props) {
        this.http = http;
        this.props = props;
    }

    public OptimizeResponse optimize(OptimizeRequest request) {
        return http.post("ai-optimize", "/v1/shortlist/optimize", request, OptimizeResponse.class,
                Duration.ofMillis(props.timeoutMs()), response -> verify(request, response));
    }

    private static void verify(OptimizeRequest asked, OptimizeResponse response) {
        if (response == null || response.selected() == null || response.status() == null) {
            throw new AiUnavailableException("The AI service sent an incomplete optimization answer");
        }
        Set<String> seen = new HashSet<>();
        double total = 0;
        for (String id : response.selected()) {
            OptimizeCandidate candidate = asked.candidates().stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
            if (candidate == null || !seen.add(id)) {
                throw new AiUnavailableException("The AI service selected an unknown or duplicated creator");
            }
            total += candidate.price();
        }
        if (response.selected().size() > asked.count() || total > asked.budget() + EPSILON) {
            throw new AiUnavailableException("The AI service broke the count or budget constraint");
        }
    }
}
