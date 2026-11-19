package com.yougc.service;

import com.yougc.dto.AiDtos.CreatorFeatures;
import com.yougc.dto.AiDtos.ScoreContext;
import com.yougc.entity.Brief;
import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.enums.CreativeRole;
import com.yougc.util.BrandFitFormula;
import com.yougc.util.BrandFitFormula.Components;
import com.yougc.util.UgcBrandFit;
import com.yougc.util.UgcFeatures;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Scoring par règles : la formule Brand Fit à poids fixes, plan B de l'IA ({@code FallbackScoringService} de la spec).
 * Pour les équipes (phase 3), les composantes qui dépendent de données absentes valent la valeur neutre ; pour les
 * campagnes UGC, la formule complète s'applique ({@link UgcBrandFit}).
 */
@Service
public class RulesScoringService implements ScoringService, UgcScoringService {

    private static final double SECONDARY_ROLE_FIT = 0.7;
    private static final double MAX_RATING = 5.0;
    private static final int HISTORY_SATURATION = 10;

    @Override
    public BrandFitFormula.Result score(Brief brief, Creator creator, CreativeRole role) {
        double category = creator.getPrimaryRole() == role ? 1.0
                : creator.getSecondaryRoles().contains(role) ? SECONDARY_ROLE_FIT : 0.0;
        double performance = creator.getRatingCount() > 0 ? ratio(creator.getRatingAvg(), MAX_RATING) : BrandFitFormula.NEUTRAL;
        double history = Math.min(1.0, creator.getRatingCount() / (double) HISTORY_SATURATION);
        return BrandFitFormula.compute(new Components(category, BrandFitFormula.NEUTRAL, BrandFitFormula.NEUTRAL,
                performance, BrandFitFormula.reliability(0, 0), history));
    }

    @Override
    public Outcome scoreAll(UgcCampaign campaign, List<ScoringInput> inputs) {
        ScoreContext context = UgcFeatures.contextOf(campaign);
        List<BrandFitFormula.Result> results = inputs.stream().map(i -> UgcBrandFit.score(context, featuresOf(i))).toList();
        return new Outcome(results, SOURCE_RULES, UgcBrandFit.FORMULA_VERSION);
    }

    /** Les données d'un candidat telles que le modèle les voit (aussi utilisées pour la clé de cache et le journal). */
    public static CreatorFeatures featuresOf(ScoringInput i) {
        return UgcFeatures.featuresOf(i.creator(), i.profile(), i.categories(), i.toneTags(), i.creator().getRatingAvg().doubleValue());
    }

    private static double ratio(BigDecimal value, double max) {
        return Math.min(1.0, Math.max(0.0, value.doubleValue() / max));
    }
}
