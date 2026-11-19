"""Configuration : tout vient de variables d'environnement (aucun secret dans le dépôt)."""
from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    #: jeton partagé avec le backend Spring (en-tête ``Authorization: Bearer``). Sans jeton, le service refuse tout appel.
    service_token: str = ""
    #: dossier d'artefacts du modèle (``meta.joblib``, ``lgbm_final.joblib``) ; absent = modèle à formule
    model_dir: str = ""
    #: clé de l'API Claude pour ``/v1/brief/generate`` ; absente = 503 (le backend se replie sur son modèle de texte)
    anthropic_api_key: str = ""
    anthropic_model: str = "claude-sonnet-5-5"
    brief_timeout_seconds: float = 20.0

    @staticmethod
    def from_env() -> "Settings":
        return Settings(
            service_token=os.getenv("AI_SERVICE_TOKEN", ""),
            model_dir=os.getenv("MODEL_DIR", ""),
            anthropic_api_key=os.getenv("ANTHROPIC_API_KEY", ""),
            anthropic_model=os.getenv("ANTHROPIC_MODEL", "claude-sonnet-5-5"),
            brief_timeout_seconds=float(os.getenv("BRIEF_TIMEOUT_SECONDS", "20")),
        )
