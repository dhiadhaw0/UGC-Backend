package com.yougc.service;

import com.yougc.entity.Brief;
import com.yougc.entity.Creator;
import com.yougc.enums.CreativeRole;
import com.yougc.util.BrandFitFormula;

/**
 * Score de compatibilité marque ↔ créateur. Aujourd'hui : implémentation par règles
 * ({@link RulesScoringService}, formule à poids fixes) ; en phase 8 : client du service IA, avec la formule
 * en repli (FallbackScoringService).
 */
public interface ScoringService {

    BrandFitFormula.Result score(Brief brief, Creator creator, CreativeRole role);
}
