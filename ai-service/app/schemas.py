"""Contrats d'API (JSON en camelCase, comme le backend Java). Les mêmes fichiers d'exemple (``contracts/``) sont
vérifiés ici et côté Java : toute dérive casse un test des deux côtés."""
from __future__ import annotations

from typing import Dict, List, Optional

from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel


class ApiModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="ignore")


# ---------------------------------------------------------------- score

class ScoreContext(ApiModel):
    kind: str = "UGC_CAMPAIGN"
    category: str = ""
    tone: str = ""
    countries: List[str] = Field(default_factory=list)
    platforms: List[str] = Field(default_factory=list)


class CreatorFeatures(ApiModel):
    id: str
    categories: List[str] = Field(default_factory=list)
    tone_tags: List[str] = Field(default_factory=list)
    audience_geo: Dict[str, float] = Field(default_factory=dict)
    engagement_rate: float = Field(0.0, ge=0.0, le=1.0)
    performance_score: float = Field(50.0, ge=0.0, le=100.0)
    reliability_score: float = Field(100.0, ge=0.0, le=100.0)
    rating_avg: float = Field(0.0, ge=0.0, le=5.0)
    rating_count: int = Field(0, ge=0)
    avg_views: int = Field(0, ge=0)
    price_per_video: float = Field(0.0, ge=0.0)


class ScoreRequest(ApiModel):
    context: ScoreContext
    creators: List[CreatorFeatures] = Field(max_length=200)


class ScoreComponents(ApiModel):
    category: float
    style: float
    audience: float
    performance: float
    reliability: float
    history: float


class CreatorScore(ApiModel):
    id: str
    score: float = Field(ge=0.0, le=1.0)
    components: ScoreComponents


class ScoreResponse(ApiModel):
    model_version: str
    scores: List[CreatorScore]


# ---------------------------------------------------------------- vues

class ViewsRequest(ApiModel):
    context: ScoreContext
    creator: CreatorFeatures


class ViewsResponse(ApiModel):
    views: int
    low: int
    high: int
    model_version: str


class ViewsBatchRequest(ApiModel):
    context: ScoreContext
    creators: List[CreatorFeatures] = Field(max_length=500)


class ViewsEstimate(ApiModel):
    id: str
    views: int
    low: int
    high: int


class ViewsBatchResponse(ApiModel):
    views: List[ViewsEstimate]
    model_version: str


# ---------------------------------------------------------------- optimisation

class Candidate(ApiModel):
    id: str
    score: float = Field(ge=0.0, le=1.0)
    price: float = Field(ge=0.0)
    tier: str = ""
    estimated_views: int = Field(0, ge=0)


class OptimizeRequest(ApiModel):
    candidates: List[Candidate] = Field(max_length=500)
    budget: float = Field(gt=0.0)
    count: int = Field(ge=1, le=120)
    target_reach: Optional[int] = Field(None, ge=0)
    max_per_tier: Optional[Dict[str, int]] = None


class OptimizeResponse(ApiModel):
    selected: List[str]
    total_price: float
    total_reach: int
    total_score: float
    reach_met: bool
    status: str


# ---------------------------------------------------------------- brief

class BriefRequest(ApiModel):
    objective: str
    product_type: str
    product_description: str = ""
    countries: List[str] = Field(default_factory=list)
    formats: List[str] = Field(default_factory=list)
    platforms: List[str] = Field(default_factory=list)
    budget: Optional[float] = Field(None, ge=0.0)
    tone: str = ""
    language: str = "fr"


class BriefDeliverable(ApiModel):
    format: str
    count: int = Field(1, ge=1)
    duration_seconds: Optional[int] = Field(None, ge=1)
    platform: Optional[str] = None


class BriefResponse(ApiModel):
    text: str = Field(min_length=1, max_length=8000)
    guidelines: str = Field(max_length=4000)
    tone: str = Field(max_length=50)
    deliverables: List[BriefDeliverable] = Field(max_length=20)
    model_version: str
