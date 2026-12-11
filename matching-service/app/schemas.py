"""Contrats d'API (JSON en camelCase, comme le backend Java et l'autre service IA).

Les champs portent le nom des variables du notebook (``slot_role`` -> ``slotRole``) ; ``features.py`` les lit sous leur
nom snake_case, d'où ``to_feature_dict``. Tous les champs de profil sont facultatifs : un champ absent est imputé avec la
valeur d'apprentissage (comme au test du notebook).
"""
from __future__ import annotations

from typing import Dict, List, Optional

from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel


class ApiModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="ignore")

    def to_feature_dict(self) -> Dict[str, object]:
        return self.model_dump(exclude={"id"})


class Slot(ApiModel):
    """Un poste à pourvoir pour un brief (un rôle) : le contexte commun à tous les candidats."""
    slot_role: str = Field(..., min_length=1, max_length=40)
    slot_quantity: Optional[float] = None
    #: budget attendu pour CE poste (montant du brief x part du poste), même unité que les tarifs
    slot_budget_amount: Optional[float] = None
    role_rate_ref_min: Optional[float] = None
    role_rate_ref_max: Optional[float] = None
    brief_style: Optional[str] = None
    brand_industry: Optional[str] = None
    production_category: Optional[str] = None
    brief_location: Optional[str] = None
    brief_lead_time_days: Optional[float] = None
    brief_timeline_days: Optional[float] = None
    brand_past_bookings: Optional[float] = None


class Candidate(ApiModel):
    #: identifiant renvoyé tel quel (identifiant du créateur côté backend)
    id: str = Field(..., min_length=1, max_length=64)
    creator_primary_role: Optional[str] = None
    creator_location: Optional[str] = None
    #: secteurs séparés par ``|`` (ex. ``FASHION|BEAUTY``)
    creator_sectors: Optional[str] = None
    #: langues séparées par ``,`` (ex. ``ar,fr,en``)
    creator_languages: Optional[str] = None
    creator_style: Optional[str] = None
    creator_quote: Optional[float] = None
    creator_rate_min: Optional[float] = None
    creator_rate_max: Optional[float] = None
    creator_tier: Optional[str] = None
    creator_country: Optional[str] = None
    creator_experience_years: Optional[float] = None
    creator_rating_avg: Optional[float] = Field(None, ge=0, le=5)
    creator_rating_count: Optional[float] = Field(None, ge=0)
    creator_turnaround_days: Optional[float] = None
    creator_account_age_days: Optional[float] = None
    creator_n_past_bookings: Optional[float] = None
    creator_portfolio_items: Optional[float] = None
    creator_skills_count: Optional[float] = None
    creator_invite_accept_rate_90d: Optional[float] = None
    creator_on_time_rate: Optional[float] = None
    creator_avg_revisions: Optional[float] = None
    creator_dispute_count: Optional[float] = None
    creator_response_time_hours: Optional[float] = None
    creator_follower_growth_30d_pct: Optional[float] = None
    creator_comment_like_ratio: Optional[float] = None
    creator_duplicate_portfolio_flag: Optional[float] = None


class MatchRequest(ApiModel):
    brief: Slot
    #: la liste COMPLÈTE des candidats du groupe (certaines variables se calculent par rapport à la liste)
    candidates: List[Candidate] = Field(..., min_length=1)


class ScoredCandidate(ApiModel):
    id: str
    #: score dans [0, 1] (sigmoïde du score brut LightGBM) ; plus haut = meilleur
    score: float
    #: 1 = meilleur candidat de la liste
    rank: int


class MatchResponse(ApiModel):
    model_version: str
    #: même ordre que la requête
    scores: List[ScoredCandidate]


class ModelInfo(ApiModel):
    model_version: str
    variant: str
    n_features: int
    nature_donnees: str
    verdict_notebook: str
    criteres_decision: List[Dict[str, object]]
    limites: List[str]
