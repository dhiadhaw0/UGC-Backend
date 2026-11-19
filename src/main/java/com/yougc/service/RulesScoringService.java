package com.yougc.service;

import com.yougc.entity.Brief;
import com.yougc.entity.Creator;
import com.yougc.enums.CreativeRole;
import com.yougc.util.BrandFitFormula;
import com.yougc.util.BrandFitFormula.Components;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Scoring par règles (phase 3). Les composantes qui dépendent de données encore absentes
 * (style, audience : profils UGC en phase 7 ; retards et refus : historique de livraisons) valent la valeur
 * neutre ou celle de la formule sans incident.
 */
@Service
public class RulesScoringService implements ScoringService {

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

    private static double ratio(BigDecimal value, double max) {
        return Math.min(1.0, Math.max(0.0, value.doubleValue() / max));
    }
}
