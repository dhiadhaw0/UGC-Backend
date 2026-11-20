package com.yougc.service;

import com.yougc.dto.AiDtos.OptimizeCandidate;
import com.yougc.dto.AiDtos.OptimizeRequest;
import com.yougc.dto.AiDtos.OptimizeResponse;
import com.yougc.entity.UgcCampaign;
import com.yougc.exception.AiRejectedException;
import com.yougc.exception.AiUnavailableException;
import com.yougc.service.AiPredictionLogger.Entry;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Choix d'une équipe sous contraintes par le service IA (OR-Tools : maximiser le Brand Fit total dans le budget restant, avec
 * le nombre de créateurs voulu et le reach visé). Utilisé seulement quand l'IA est activée ; toute indisponibilité, toute
 * réponse invalide ou vide laisse la main au repli (les N meilleurs scores), sans erreur pour l'utilisateur.
 */
@Service
public class AiShortlistOptimizer {

    private static final Logger log = LoggerFactory.getLogger(AiShortlistOptimizer.class);
    /** Limite du service Python : 500 candidats par appel. */
    static final int MAX_CANDIDATES = 500;

    /** Un candidat tel que l'optimiseur le voit. */
    public record Option(UUID creatorId, double score, BigDecimal price, String tier, long estimatedViews) {
    }

    private final AiOptimizeClient client;
    private final AiFeatureFlag flag;
    private final AiPredictionLogger logger;
    private final MeterRegistry metrics;

    public AiShortlistOptimizer(AiOptimizeClient client, AiFeatureFlag flag, AiPredictionLogger logger, MeterRegistry metrics) {
        this.client = client;
        this.flag = flag;
        this.logger = logger;
        this.metrics = metrics;
    }

    /**
     * @param options         candidats triés du meilleur au moins bon score
     * @param count           nombre de créateurs à ajouter
     * @param remainingBudget budget de la campagne moins ce qui est déjà engagé
     * @param remainingReach  reach restant à atteindre (0 ou moins : aucun objectif)
     * @return les créateurs choisis, ou vide si l'IA est inactive, indisponible ou n'a rien choisi
     */
    public Optional<List<UUID>> select(UgcCampaign campaign, List<Option> options, int count, BigDecimal remainingBudget, long remainingReach) {
        if (!flag.enabled() || options.isEmpty() || count <= 0 || remainingBudget.signum() <= 0) {
            return Optional.empty();
        }
        List<OptimizeCandidate> candidates = options.stream().limit(MAX_CANDIDATES)
                .map(o -> new OptimizeCandidate(o.creatorId().toString(), o.score(), o.price().doubleValue(), o.tier(), o.estimatedViews())).toList();
        OptimizeRequest request = new OptimizeRequest(candidates, remainingBudget.doubleValue(), Math.min(count, 120),
                remainingReach > 0 ? remainingReach : null, null);
        long started = System.nanoTime();
        try {
            OptimizeResponse response = client.optimize(request);
            int latency = (int) ((System.nanoTime() - started) / 1_000_000);
            Map<String, Object> features = new LinkedHashMap<>();
            features.put("candidates", candidates.size());
            features.put("budget", request.budget());
            features.put("count", request.count());
            features.put("targetReach", request.targetReach());
            features.put("selected", response.selected());
            features.put("totalPrice", response.totalPrice());
            features.put("totalReach", response.totalReach());
            features.put("status", response.status());
            logger.log(List.of(new Entry("OPTIMIZE", "AI", "optimizer", campaign.getId(), null, features, null, latency)));
            if (response.selected().isEmpty()) {
                metrics.counter("yougc.ai.optimize", "source", "empty").increment();
                return Optional.empty();
            }
            metrics.counter("yougc.ai.optimize", "source", "ai").increment();
            return Optional.of(response.selected().stream().map(UUID::fromString).toList());
        } catch (AiUnavailableException | AiRejectedException | IllegalArgumentException e) {
            log.warn("AI optimization unavailable for campaign {}, keeping the best scores: {}", campaign.getId(), e.getMessage());
            metrics.counter("yougc.ai.optimize", "source", "rules").increment();
            return Optional.empty();
        }
    }
}
