"""Chargement et exécution du modèle de classement (LightGBM ``lambdarank``) exporté par le notebook.

Si un artefact manque ou est incohérent, le modèle n'est PAS chargé : le service reste en vie (``/health``) mais refuse de
scorer (503). C'est le backend qui se replie alors sur son tri codé ; ce service ne fabrique jamais un faux score.
"""
from __future__ import annotations

import json
import logging
import os
from dataclasses import dataclass
from typing import Any, Dict, List, Optional

import numpy as np

from . import features as F

log = logging.getLogger("yougc.matching")

MODEL_FILE = "model.txt"
SPEC_FILE = "feature_spec.json"
CARD_FILE = "model_card.json"


class ModelNotLoaded(RuntimeError):
    """Aucun modèle utilisable."""


@dataclass
class TeamMatchModel:
    booster: Any
    spec: Dict[str, Any]
    card: Dict[str, Any]

    @property
    def version(self) -> str:
        return f"team-match-lgbm-{self.spec['version']}"

    @property
    def variant(self) -> str:
        return self.spec["variant"]

    def score(self, brief: Dict[str, Any], candidates: List[Dict[str, Any]]) -> np.ndarray:
        """Scores dans [0, 1], dans l'ordre des candidats."""
        matrix = F.build_features(brief, candidates, self.spec, self.variant)
        return F.score_from_raw(self.booster.predict(matrix))


def load_model(model_dir: Optional[str]) -> Optional[TeamMatchModel]:
    """Charge le modèle ; renvoie ``None`` (et journalise la raison) s'il est absent ou incohérent."""
    if not model_dir:
        log.warning("MODEL_DIR is empty: the matching model is not loaded")
        return None
    try:
        import lightgbm as lgb

        spec_path = os.path.join(model_dir, SPEC_FILE)
        with open(spec_path, encoding="utf-8") as fh:
            spec = json.load(fh)
        variant = spec["variant"]
        expected = F.FEATURES[variant]
        if spec.get("features", {}).get(variant) != expected:
            raise ValueError("feature_spec.json does not match features.py (same names, same order required)")
        booster = lgb.Booster(model_file=os.path.join(model_dir, MODEL_FILE))
        if booster.num_feature() != len(expected):
            raise ValueError(f"model expects {booster.num_feature()} features, spec has {len(expected)}")
        card: Dict[str, Any] = {}
        card_path = os.path.join(model_dir, CARD_FILE)
        if os.path.exists(card_path):
            with open(card_path, encoding="utf-8") as fh:
                card = json.load(fh)
        model = TeamMatchModel(booster, spec, card)
        log.info("matching model loaded: %s (variant %s, %d features)", model.version, variant, len(expected))
        return model
    except Exception as exc:  # noqa: BLE001 - tout échec de chargement = pas de modèle, jamais un crash au démarrage
        log.error("matching model not loaded (%s: %s)", type(exc).__name__, exc)
        return None
