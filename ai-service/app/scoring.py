"""Brand Fit : formule à poids fixes (plan B, identique à celle du backend Java) et modèle LightGBM quand ses
artefacts sont présents.

    BrandFit = 0.35·C + 0.25·S + 0.15·A + 0.15·P + 0.05·R + 0.05·H

C = catégorie, S = style (ton), A = audience, P = performance, R = fiabilité, H = historique, chacun dans [0, 1].
"""
from __future__ import annotations

import logging
import math
from pathlib import Path
from typing import List, Optional, Protocol

from .schemas import CreatorFeatures, CreatorScore, ScoreComponents, ScoreContext

log = logging.getLogger("yougc.ai.scoring")

W_CATEGORY, W_STYLE, W_AUDIENCE, W_PERFORMANCE, W_RELIABILITY, W_HISTORY = 0.35, 0.25, 0.15, 0.15, 0.05, 0.05
NEUTRAL = 0.5
#: taux d'engagement jugé excellent (10 %) : au-delà, la composante vaut 1
ENGAGEMENT_EXCELLENT = 0.10
#: nombre d'avis au-delà duquel l'historique est jugé complet
HISTORY_SATURATION = 10
FORMULA_VERSION = "formula-v1"
FEATURE_ORDER = ["category", "style", "audience", "performance", "reliability", "history"]


def clamp01(value: float) -> float:
    return min(1.0, max(0.0, value))


def round4(value: float) -> float:
    """Arrondi à 4 décimales « demi supérieur », comme ``Math.round`` côté Java (pas l'arrondi bancaire de Python)."""
    return math.floor(value * 10_000 + 0.5) / 10_000


def components(context: ScoreContext, c: CreatorFeatures) -> ScoreComponents:
    categories = {x.strip().lower() for x in c.categories}
    tone_tags = {x.strip().lower() for x in c.tone_tags}
    category_wanted = context.category.strip().lower()
    tone_wanted = context.tone.strip().lower()

    category = NEUTRAL if not categories else (1.0 if category_wanted in categories else 0.3)
    style = NEUTRAL if (not tone_wanted or not tone_tags) else (1.0 if tone_wanted in tone_tags else 0.2)
    audience = NEUTRAL
    if context.countries and c.audience_geo:
        audience = min(1.0, sum(c.audience_geo.get(country, 0.0) for country in context.countries))
    performance = 0.5 * clamp01(c.performance_score / 100.0) + 0.5 * clamp01(c.engagement_rate / ENGAGEMENT_EXCELLENT)
    reliability = clamp01(c.reliability_score / 100.0)
    history = min(1.0, c.rating_count / HISTORY_SATURATION)
    return ScoreComponents(category=category, style=style, audience=audience, performance=performance,
                           reliability=reliability, history=history)


def formula(comp: ScoreComponents) -> float:
    raw = (W_CATEGORY * comp.category + W_STYLE * comp.style + W_AUDIENCE * comp.audience
           + W_PERFORMANCE * comp.performance + W_RELIABILITY * comp.reliability + W_HISTORY * comp.history)
    return clamp01(round4(raw))


class BrandFitModel(Protocol):
    version: str

    def score(self, context: ScoreContext, creators: List[CreatorFeatures]) -> List[CreatorScore]: ...


class FormulaModel:
    """Modèle déterministe : la formule à poids fixes. Utilisé sans artefacts, et pour les tests."""

    version = FORMULA_VERSION

    def score(self, context: ScoreContext, creators: List[CreatorFeatures]) -> List[CreatorScore]:
        out = []
        for c in creators:
            comp = components(context, c)
            out.append(CreatorScore(id=c.id, score=formula(comp), components=comp))
        return out


class LightGbmModel:
    """Modèle appris (artefacts du notebook) : prédit le score à partir des 6 composantes.

    ``meta.joblib`` : ``{"version": str, "features": [...]}`` ; ``lgbm_final.joblib`` : un régresseur LightGBM.
    Les composantes affichées restent celles de la formule (explicables) ; seul le score global vient du modèle,
    borné à [0, 1] quoi qu'il prédise.
    """

    def __init__(self, regressor, version: str, features: List[str]):
        self._regressor = regressor
        self.version = version
        self._features = features

    def score(self, context: ScoreContext, creators: List[CreatorFeatures]) -> List[CreatorScore]:
        comps = [components(context, c) for c in creators]
        if not comps:
            return []
        rows = [[getattr(comp, f) for f in self._features] for comp in comps]
        predicted = self._regressor.predict(rows)
        return [CreatorScore(id=c.id, score=clamp01(round4(float(p))), components=comp)
                for c, comp, p in zip(creators, comps, predicted)]


def load_model(model_dir: Optional[str]) -> BrandFitModel:
    """Charge le modèle appris s'il existe, sinon la formule (plan B). Un artefact illisible ne bloque jamais le service."""
    if not model_dir:
        return FormulaModel()
    directory = Path(model_dir)
    meta_path, model_path = directory / "meta.joblib", directory / "lgbm_final.joblib"
    if not (meta_path.is_file() and model_path.is_file()):
        log.warning("No model artifacts in %s: falling back to the fixed-weight formula", directory)
        return FormulaModel()
    try:
        import joblib  # import tardif : inutile sans artefacts

        meta = joblib.load(meta_path)
        features = list(meta.get("features", FEATURE_ORDER))
        if sorted(features) != sorted(FEATURE_ORDER):
            raise ValueError(f"unexpected feature set {features}")
        return LightGbmModel(joblib.load(model_path), str(meta.get("version", directory.name)), features)
    except Exception:  # noqa: BLE001 - tout échec de chargement => repli, jamais d'arrêt du service
        log.exception("Could not load the model from %s: falling back to the fixed-weight formula", directory)
        return FormulaModel()
