"""Application FastAPI : appelée uniquement par le backend Spring (jeton partagé obligatoire)."""
from __future__ import annotations

import hmac
import logging
from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException, status

from . import optimizer, views
from .brief import BriefGenerationError, BriefLlm, build_llm
from .config import Settings
from .schemas import (BriefRequest, BriefResponse, OptimizeRequest, OptimizeResponse, ScoreRequest, ScoreResponse,
                      ViewsBatchRequest, ViewsBatchResponse, ViewsRequest, ViewsResponse)
from .scoring import BrandFitModel, load_model

log = logging.getLogger("yougc.ai")


def create_app(settings: Optional[Settings] = None, model: Optional[BrandFitModel] = None,
               brief_llm: Optional[BriefLlm] = None) -> FastAPI:
    settings = settings or Settings.from_env()
    model = model or load_model(settings.model_dir)
    if brief_llm is None:
        brief_llm = build_llm(settings.anthropic_api_key, settings.anthropic_model, settings.brief_timeout_seconds)
    if not settings.service_token:
        log.warning("AI_SERVICE_TOKEN is not set: every endpoint except /health will answer 503")

    app = FastAPI(title="YouGC AI service", version="1.0.0")

    def authenticate(authorization: Optional[str] = Header(default=None)) -> None:
        if not settings.service_token:
            raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "service token not configured")
        expected = f"Bearer {settings.service_token}"
        if authorization is None or not hmac.compare_digest(authorization.encode(), expected.encode()):
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid service token")

    @app.get("/health")
    def health() -> dict:
        return {"status": "UP", "model": model.version, "briefBackend": "llm" if brief_llm else "unavailable"}

    @app.post("/v1/score", response_model=ScoreResponse, response_model_by_alias=True, dependencies=[Depends(authenticate)])
    def score(request: ScoreRequest) -> ScoreResponse:
        return ScoreResponse(model_version=model.version, scores=model.score(request.context, request.creators))

    @app.post("/v1/predict/views", response_model=ViewsResponse, response_model_by_alias=True,
              dependencies=[Depends(authenticate)])
    def predict_views(request: ViewsRequest) -> ViewsResponse:
        return views.predict_views(request.context, request.creator)

    @app.post("/v1/predict/views/batch", response_model=ViewsBatchResponse, response_model_by_alias=True,
              dependencies=[Depends(authenticate)])
    def predict_views_batch(request: ViewsBatchRequest) -> ViewsBatchResponse:
        return views.predict_views_batch(request.context, request.creators)

    @app.post("/v1/shortlist/optimize", response_model=OptimizeResponse, response_model_by_alias=True,
              dependencies=[Depends(authenticate)])
    def optimize(request: OptimizeRequest) -> OptimizeResponse:
        try:
            return optimizer.optimize(request)
        except ValueError as e:
            raise HTTPException(422, str(e)) from e

    @app.post("/v1/brief/generate", response_model=BriefResponse, response_model_by_alias=True,
              dependencies=[Depends(authenticate)])
    def generate_brief(request: BriefRequest) -> BriefResponse:
        if brief_llm is None:
            raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "no LLM configured (ANTHROPIC_API_KEY)")
        try:
            return brief_llm.generate(request)
        except BriefGenerationError as e:
            log.warning("Brief generation failed: %s", e)
            raise HTTPException(status.HTTP_502_BAD_GATEWAY, str(e)) from e

    return app


app = create_app()
