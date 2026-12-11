"""Configuration : tout vient de variables d'environnement (aucun secret dans le dépôt)."""
from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    #: jeton partagé avec le backend Spring (``Authorization: Bearer``). Sans jeton, tout appel (sauf /health) répond 503.
    service_token: str = ""
    #: dossier d'artefacts (``model.txt``, ``feature_spec.json``, ``model_card.json``)
    model_dir: str = os.path.join("artifacts", "team_matching_model")
    #: nombre maximal de candidats par appel (le backend en envoie au plus 300 par rôle)
    max_candidates: int = 500

    @staticmethod
    def from_env() -> "Settings":
        default = Settings()
        return Settings(
            service_token=os.getenv("MATCHING_SERVICE_TOKEN", ""),
            model_dir=os.getenv("MODEL_DIR", default.model_dir),
            max_candidates=int(os.getenv("MAX_CANDIDATES", str(default.max_candidates))),
        )
