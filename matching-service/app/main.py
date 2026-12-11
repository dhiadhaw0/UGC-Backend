"""Microservice de matching d'équipes : appelé uniquement par le backend Spring (jeton partagé obligatoire)."""
from __future__ import annotations

import hmac
import logging
from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException, status

from .config import Settings
from .model import TeamMatchModel, load_model
from .schemas import MatchRequest, MatchResponse, ModelInfo, ScoredCandidate

log = logging.getLogger("yougc.matching")


def create_app(settings: Optional[Settings] = None, model: Optional[TeamMatchModel] = None) -> FastAPI:
    settings = settings or Settings.from_env()
    if model is None:
        model = load_model(settings.model_dir)
    if not settings.service_token:
        log.warning("MATCHING_SERVICE_TOKEN is not set: every endpoint except /health will answer 503")

    app = FastAPI(title="YouGC matching service", version="1.0.0")

    def authenticate(authorization: Optional[str] = Header(default=None)) -> None:
        if not settings.service_token:
            raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "service token not configured")
        expected = f"Bearer {settings.service_token}"
        if authorization is None or not hmac.compare_digest(authorization.encode(), expected.encode()):
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid service token")

    def loaded_model() -> TeamMatchModel:
        if model is None:
            raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "matching model not loaded")
        return model

    @app.get("/health")
    def health() -> dict:
        return {"status": "UP", "modelLoaded": model is not None, "model": model.version if model else None}

    @app.get("/v1/model", response_model=ModelInfo, response_model_by_alias=True, dependencies=[Depends(authenticate)])
    def model_info() -> ModelInfo:
        m = loaded_model()
        card = m.card
        return ModelInfo(model_version=m.version, variant=m.variant, n_features=len(m.spec["features"][m.variant]),
                         nature_donnees=card.get("donnees", {}).get("nature", m.spec.get("dataset", "")),
                         verdict_notebook=card.get("verdict", ""),
                         criteres_decision=card.get("criteres_decision", []), limites=card.get("limites", []))

    @app.post("/v1/match/score", response_model=MatchResponse, response_model_by_alias=True,
              dependencies=[Depends(authenticate)])
    def match_score(request: MatchRequest) -> MatchResponse:
        m = loaded_model()
        if len(request.candidates) > settings.max_candidates:
            raise HTTPException(422,
                                f"too many candidates (max {settings.max_candidates})")
        ids = [c.id for c in request.candidates]
        if len(set(ids)) != len(ids):
            raise HTTPException(422, "duplicate candidate id")
        scores = m.score(request.brief.to_feature_dict(), [c.to_feature_dict() for c in request.candidates])
        # rang 1 = meilleur ; à score égal, l'ordre de la requête décide (stable)
        order = sorted(range(len(scores)), key=lambda i: (-scores[i], i))
        rank = {i: r + 1 for r, i in enumerate(order)}
        return MatchResponse(model_version=m.version,
                             scores=[ScoredCandidate(id=ids[i], score=float(scores[i]), rank=rank[i])
                                     for i in range(len(ids))])

    return app


app = create_app()
