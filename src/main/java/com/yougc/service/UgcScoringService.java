package com.yougc.service;

import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCreatorProfile;
import com.yougc.util.BrandFitFormula;

import java.util.List;
import java.util.Set;

/**
 * Brand Fit des créateurs pour une campagne UGC. L'implémentation principale ({@link AiUgcScoringService}) interroge
 * le service IA quand il est activé, avec les règles ({@link RulesScoringService}) en repli.
 */
public interface UgcScoringService {

    String SOURCE_AI = "AI";
    String SOURCE_RULES = "RULES";

    /**
     * @param categories noms de catégories du créateur (en minuscules)
     * @param toneTags   étiquettes de ton du créateur (en minuscules)
     */
    record ScoringInput(Creator creator, UgcCreatorProfile profile, Set<String> categories, Set<String> toneTags) {
    }

    /**
     * @param results      un résultat par entrée, dans le même ordre
     * @param source       {@code AI} (tous les scores viennent du service IA ou de son cache) ou {@code RULES}
     *                     (au moins un score vient de la formule de repli)
     * @param modelVersion version du modèle ou de la formule
     */
    record Outcome(List<BrandFitFormula.Result> results, String source, String modelVersion) {
    }

    Outcome scoreAll(UgcCampaign campaign, List<ScoringInput> inputs);

    /**
     * Vues prévues par le service IA, par identifiant de créateur. Vide quand l'IA est inactive ou en panne : l'appelant garde
     * alors la formule locale (identique à celle du service tant qu'aucun modèle de régression n'est livré).
     */
    default java.util.Map<java.util.UUID, Long> predictViews(UgcCampaign campaign, List<ScoringInput> inputs) {
        return java.util.Map.of();
    }
}
