package com.yougc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yougc.config.AiProperties;
import com.yougc.dto.AiDtos.CreatorFeatures;
import com.yougc.dto.AiDtos.CreatorScore;
import com.yougc.dto.AiDtos.ScoreContext;
import com.yougc.entity.UgcCampaign;
import com.yougc.exception.AiRejectedException;
import com.yougc.exception.AiUnavailableException;
import com.yougc.service.AiPredictionLogger.Entry;
import com.yougc.service.ScoreCache.Cached;
import com.yougc.util.BrandFitFormula;
import com.yougc.util.BrandFitFormula.Components;
import com.yougc.util.UgcBrandFit;
import com.yougc.util.UgcFeatures;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Scoring UGC de référence : service IA par lots (cache Redis d'1 h, journal des prédictions), formule Java en repli.
 * <ol>
 *   <li>IA désactivée (paramètre {@code ai_enabled}) ou non configurée : formule Java, aucun appel réseau ;</li>
 *   <li>sinon, les scores en cache sont servis, les autres demandés au service IA par lots de 200 ;</li>
 *   <li>lot en échec (panne, délai, circuit ouvert, réponse incohérente) : formule Java pour ce lot, sans erreur pour
 *       l'utilisateur ; le résultat est alors marqué {@code RULES} et jamais mis en cache.</li>
 * </ol>
 */
@Service
@Primary
public class AiUgcScoringService implements UgcScoringService {

    private static final Logger log = LoggerFactory.getLogger(AiUgcScoringService.class);

    private final RulesScoringService rules;
    private final AiScoringClient client;
    private final AiViewsClient viewsClient;
    private final ScoreCache cache;
    private final AiPredictionLogger logger;
    private final AiFeatureFlag flag;
    private final AiProperties props;
    private final ObjectMapper mapper;
    private final MeterRegistry metrics;

    public AiUgcScoringService(RulesScoringService rules, AiScoringClient client, AiViewsClient viewsClient, ScoreCache cache, AiPredictionLogger logger,
                               AiFeatureFlag flag, AiProperties props, ObjectMapper mapper, MeterRegistry metrics) {
        this.rules = rules;
        this.client = client;
        this.viewsClient = viewsClient;
        this.cache = cache;
        this.logger = logger;
        this.flag = flag;
        this.props = props;
        this.mapper = mapper;
        this.metrics = metrics;
    }

    @Override
    public Outcome scoreAll(UgcCampaign campaign, List<ScoringInput> inputs) {
        if (inputs.isEmpty() || !flag.enabled()) {
            return rules.scoreAll(campaign, inputs);
        }
        ScoreContext context = UgcFeatures.contextOf(campaign);
        List<CreatorFeatures> features = inputs.stream().map(RulesScoringService::featuresOf).toList();
        List<String> keys = features.stream().map(f -> cacheKey(campaign.getId(), context, f)).toList();

        BrandFitFormula.Result[] results = new BrandFitFormula.Result[inputs.size()];
        String aiVersion = null;
        boolean everythingFromAi = true;
        List<Integer> missing = new ArrayList<>();
        Map<String, Cached> cached = cache.getAll(keys);
        for (int i = 0; i < inputs.size(); i++) {
            Cached hit = cached.get(keys.get(i));
            if (hit != null && validResult(hit.score()) != null) {
                results[i] = validResult(hit.score());
                aiVersion = hit.modelVersion();
            } else {
                missing.add(i);
            }
        }

        Map<String, Cached> fresh = new HashMap<>();
        List<Entry> journal = new ArrayList<>();
        for (int from = 0; from < missing.size(); from += props.batchSize()) {
            List<Integer> batch = missing.subList(from, Math.min(missing.size(), from + props.batchSize()));
            long started = System.nanoTime();
            try {
                var response = client.score(context, batch.stream().map(features::get).toList());
                int latency = (int) ((System.nanoTime() - started) / 1_000_000);
                Map<String, CreatorScore> byId = response.scores().stream().collect(Collectors.toMap(CreatorScore::id, s -> s));
                for (int i : batch) {
                    CreatorScore s = byId.get(features.get(i).id());
                    results[i] = validResultOrThrow(s);
                    fresh.put(keys.get(i), new Cached(response.modelVersion(), s));
                    journal.add(entry(SOURCE_AI, response.modelVersion(), campaign.getId(), context, features.get(i), s.score(), latency));
                }
                aiVersion = response.modelVersion();
            } catch (AiUnavailableException | AiRejectedException | IllegalArgumentException e) {
                log.warn("AI scoring unavailable for {} creator(s) of campaign {}, using the formula: {}", batch.size(), campaign.getId(), e.getMessage());
                everythingFromAi = false;
                Outcome fallback = rules.scoreAll(campaign, batch.stream().map(inputs::get).toList());
                for (int k = 0; k < batch.size(); k++) {
                    int i = batch.get(k);
                    results[i] = fallback.results().get(k);
                    journal.add(entry(SOURCE_RULES, fallback.modelVersion(), campaign.getId(), context, features.get(i), results[i].score(), null));
                }
            }
        }
        cache.putAll(fresh);
        logger.log(journal);
        metrics.counter("yougc.ai.cache", "result", "hit").increment(inputs.size() - missing.size());
        metrics.counter("yougc.ai.cache", "result", "miss").increment(missing.size());
        metrics.counter("yougc.ai.scoring", "source", everythingFromAi ? SOURCE_AI : SOURCE_RULES).increment();
        return everythingFromAi && aiVersion != null
                ? new Outcome(List.of(results), SOURCE_AI, aiVersion)
                : new Outcome(List.of(results), SOURCE_RULES, UgcBrandFit.FORMULA_VERSION);
    }

    /** Prévision de vues par lots de 200 ; un lot en échec est simplement absent du résultat (formule locale pour ses créateurs). */
    @Override
    public Map<UUID, Long> predictViews(UgcCampaign campaign, List<ScoringInput> inputs) {
        Map<UUID, Long> out = new HashMap<>();
        if (inputs.isEmpty() || !flag.enabled()) {
            return out;
        }
        ScoreContext context = UgcFeatures.contextOf(campaign);
        List<CreatorFeatures> features = inputs.stream().map(RulesScoringService::featuresOf).toList();
        List<Entry> journal = new ArrayList<>();
        for (int from = 0; from < features.size(); from += props.batchSize()) {
            List<CreatorFeatures> batch = features.subList(from, Math.min(features.size(), from + props.batchSize()));
            long started = System.nanoTime();
            try {
                var response = viewsClient.predict(context, batch);
                int latency = (int) ((System.nanoTime() - started) / 1_000_000);
                Map<String, CreatorFeatures> byId = batch.stream().collect(Collectors.toMap(CreatorFeatures::id, f -> f));
                for (var estimate : response.views()) {
                    out.put(UUID.fromString(estimate.id()), estimate.views());
                    Map<String, Object> entryFeatures = new LinkedHashMap<>();
                    entryFeatures.put("context", context);
                    entryFeatures.put("creator", byId.get(estimate.id()));
                    entryFeatures.put("views", estimate.views());
                    entryFeatures.put("low", estimate.low());
                    entryFeatures.put("high", estimate.high());
                    journal.add(new Entry("VIEWS", SOURCE_AI, response.modelVersion(), campaign.getId(), UUID.fromString(estimate.id()),
                            entryFeatures, null, latency));
                }
                metrics.counter("yougc.ai.views", "source", "ai").increment(batch.size());
            } catch (AiUnavailableException | AiRejectedException | IllegalArgumentException e) {
                log.warn("AI views prediction unavailable for {} creator(s) of campaign {}, using the formula: {}", batch.size(), campaign.getId(), e.getMessage());
                metrics.counter("yougc.ai.views", "source", "rules").increment(batch.size());
            }
        }
        logger.log(journal);
        return out;
    }

    // ------------------------------------------------------------------ outils

    private static Entry entry(String source, String version, UUID campaignId, ScoreContext context, CreatorFeatures f, double score,
                               Integer latency) {
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("context", context);
        features.put("creator", f);
        return new Entry("SCORE", source, version, campaignId, UUID.fromString(f.id()), features, score, latency);
    }

    private static BrandFitFormula.Result validResult(CreatorScore s) {
        try {
            return validResultOrThrow(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Le score et ses 6 composantes doivent être dans [0, 1] ({@link Components} le contrôle). */
    private static BrandFitFormula.Result validResultOrThrow(CreatorScore s) {
        if (s == null || s.components() == null || Double.isNaN(s.score()) || s.score() < 0.0 || s.score() > 1.0) {
            throw new IllegalArgumentException("invalid score");
        }
        var c = s.components();
        return new BrandFitFormula.Result(s.score(), new Components(c.category(), c.style(), c.audience(), c.performance(),
                c.reliability(), c.history()));
    }

    /** {@code brandfit:<campagne>:<créateur>:<empreinte des données envoyées>} : changer une donnée change la clé. */
    private String cacheKey(UUID campaignId, ScoreContext context, CreatorFeatures f) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha.digest((mapper.writeValueAsString(context) + mapper.writeValueAsString(f)).getBytes(StandardCharsets.UTF_8));
            return ScoreCache.PREFIX + campaignId + ":" + f.id() + ":" + HexFormat.of().formatHex(digest, 0, 8);
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
