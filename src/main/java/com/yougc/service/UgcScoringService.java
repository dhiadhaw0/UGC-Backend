package com.yougc.service;

import com.yougc.entity.Creator;
import com.yougc.entity.UgcCampaign;
import com.yougc.entity.UgcCreatorProfile;
import com.yougc.util.BrandFitFormula;

import java.util.Set;

/**
 * Brand Fit d'un créateur pour une campagne UGC. Aujourd'hui : règles ({@link RulesScoringService}) ; en phase 8 :
 * le service IA, avec ces mêmes règles en repli.
 */
public interface UgcScoringService {

    /**
     * @param categories noms de catégories du créateur (en minuscules)
     * @param toneTags   étiquettes de ton du créateur (en minuscules)
     */
    BrandFitFormula.Result score(UgcCampaign campaign, Creator creator, UgcCreatorProfile profile, Set<String> categories,
                                 Set<String> toneTags);
}
