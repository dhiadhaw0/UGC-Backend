package com.yougc.dto;

import java.util.List;
import java.util.Map;

/**
 * Contrat d'échange avec le service IA (JSON en camelCase). Les fichiers d'exemple du dossier {@code contracts/}
 * sont vérifiés ici et côté Python : toute dérive casse un test des deux côtés.
 */
public final class AiDtos {

    private AiDtos() {
    }

    // ------------------------------------------------------------------ score

    /** La campagne (ou la marque) pour laquelle on note les créateurs. */
    public record ScoreContext(String kind, String category, String tone, List<String> countries, List<String> platforms) {
    }

    /** Les données d'un créateur, sans identité : ce que le modèle voit. */
    public record CreatorFeatures(String id, List<String> categories, List<String> toneTags, Map<String, Double> audienceGeo,
                                  double engagementRate, double performanceScore, double reliabilityScore, double ratingAvg,
                                  int ratingCount, long avgViews, double pricePerVideo) {
    }

    public record ScoreRequest(ScoreContext context, List<CreatorFeatures> creators) {
    }

    public record ScoreComponents(double category, double style, double audience, double performance, double reliability,
                                  double history) {
    }

    public record CreatorScore(String id, double score, ScoreComponents components) {
    }

    public record ScoreResponse(String modelVersion, List<CreatorScore> scores) {
    }

    // ------------------------------------------------------------------ vues

    public record ViewsRequest(ScoreContext context, CreatorFeatures creator) {
    }

    public record ViewsResponse(long views, long low, long high, String modelVersion) {
    }

    // ------------------------------------------------------------------ brief

    public record BriefRequest(String objective, String productType, String productDescription, List<String> countries,
                               List<String> formats, List<String> platforms, Double budget, String tone, String language) {
    }

    public record BriefDeliverable(String format, int count, Integer durationSeconds, String platform) {
    }

    public record BriefResponse(String text, String guidelines, String tone, List<BriefDeliverable> deliverables,
                                String modelVersion) {
    }
}
