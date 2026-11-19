"""Choix d'une shortlist sous contraintes (OR-Tools CP-SAT) : maximiser le Brand Fit total avec un budget, un nombre
de créateurs, un reach cible et un plafond par tier.

Trois passes, de la plus exigeante à la plus souple : (1) exactement ``count`` créateurs ET reach atteint ;
(2) exactement ``count`` créateurs (reach non atteint) ; (3) autant de créateurs que possible (au plus ``count``).
"""
from __future__ import annotations

from typing import List, Optional

from ortools.sat.python import cp_model

from .schemas import Candidate, OptimizeRequest, OptimizeResponse

SCORE_SCALE = 10_000  # les scores [0, 1] deviennent des entiers pour CP-SAT


def _cents(value: float) -> int:
    return int(round(value * 100))


def _solve(req: OptimizeRequest, exact_count: bool, enforce_reach: bool) -> Optional[List[Candidate]]:
    model = cp_model.CpModel()
    picks = [model.NewBoolVar(f"x{i}") for i in range(len(req.candidates))]
    model.Add(sum(_cents(c.price) * x for c, x in zip(req.candidates, picks)) <= _cents(req.budget))
    if exact_count:
        model.Add(sum(picks) == req.count)
    else:
        model.Add(sum(picks) <= req.count)
    if enforce_reach and req.target_reach:
        model.Add(sum(c.estimated_views * x for c, x in zip(req.candidates, picks)) >= req.target_reach)
    for tier, cap in (req.max_per_tier or {}).items():
        model.Add(sum(x for c, x in zip(req.candidates, picks) if c.tier == tier) <= cap)
    # Quand le nombre est libre, chaque créateur retenu pèse plus lourd que n'importe quel écart de score.
    bonus = (SCORE_SCALE + 1) if not exact_count else 0
    model.Maximize(sum((round(c.score * SCORE_SCALE) + bonus) * x for c, x in zip(req.candidates, picks)))
    solver = cp_model.CpSolver()
    solver.parameters.max_time_in_seconds = 5.0
    solver.parameters.num_workers = 1  # résultat déterministe
    status = solver.Solve(model)
    if status not in (cp_model.OPTIMAL, cp_model.FEASIBLE):
        return None
    return [c for c, x in zip(req.candidates, picks) if solver.Value(x)]


def optimize(req: OptimizeRequest) -> OptimizeResponse:
    ids = [c.id for c in req.candidates]
    if len(set(ids)) != len(ids):
        raise ValueError("candidate ids must be unique")
    for exact, reach, label in ((True, True, "OPTIMAL"), (True, False, "REACH_NOT_MET"), (False, False, "PARTIAL")):
        if exact and len(req.candidates) < req.count:
            continue
        chosen = _solve(req, exact_count=exact, enforce_reach=reach)
        if chosen is not None and (chosen or exact):
            total_reach = sum(c.estimated_views for c in chosen)
            return OptimizeResponse(
                selected=[c.id for c in chosen],
                total_price=round(sum(c.price for c in chosen), 2),
                total_reach=total_reach,
                total_score=round(sum(c.score for c in chosen), 4),
                reach_met=(not req.target_reach) or total_reach >= req.target_reach,
                status=label)
    return OptimizeResponse(selected=[], total_price=0.0, total_reach=0, total_score=0.0,
                            reach_met=not req.target_reach, status="INFEASIBLE")
