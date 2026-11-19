"""Prévision de vues : formule d'abord, régression quand l'historique suffira.

    VuesPrédites = VuesMoy × MultCatégorie × Tendance × IndiceFiabilité

MultCatégorie : 1,1 si la catégorie du créateur correspond au produit, 0,9 sinon, 1,0 si inconnue.
Tendance : 1,0 tant qu'aucun historique de vues n'existe. IndiceFiabilité : fiabilité/100 bornée à [0,5 ; 1].
Intervalle : ±25 %.
"""
from __future__ import annotations

import math

from .schemas import CreatorFeatures, ScoreContext, ViewsResponse

VIEWS_VERSION = "views-formula-v1"
CATEGORY_MATCH, CATEGORY_MISMATCH = 1.1, 0.9
TREND = 1.0
INTERVAL = 0.25


def _round(value: float) -> int:
    return int(math.floor(value + 0.5))


def predict_views(context: ScoreContext, creator: CreatorFeatures) -> ViewsResponse:
    categories = {c.strip().lower() for c in creator.categories}
    if not categories:
        category_multiplier = 1.0
    else:
        category_multiplier = CATEGORY_MATCH if context.category.strip().lower() in categories else CATEGORY_MISMATCH
    reliability_index = min(1.0, max(0.5, creator.reliability_score / 100.0))
    views = creator.avg_views * category_multiplier * TREND * reliability_index
    return ViewsResponse(views=_round(views), low=_round(views * (1 - INTERVAL)), high=_round(views * (1 + INTERVAL)),
                         model_version=VIEWS_VERSION)
