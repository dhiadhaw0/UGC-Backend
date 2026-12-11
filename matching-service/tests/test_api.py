import copy

import pytest

from tests.conftest import AUTH, payload


@pytest.fixture
def case(golden):
    return golden["cases"][0]


def test_health_is_public_and_reports_the_model(client):
    r = client.get("/health")
    assert r.status_code == 200
    body = r.json()
    assert body["status"] == "UP" and body["modelLoaded"] is True
    assert body["model"].startswith("team-match-lgbm-")


def test_health_stays_up_without_model(client_without_model):
    r = client_without_model.get("/health")
    assert r.status_code == 200 and r.json()["modelLoaded"] is False


def test_score_requires_the_token(client, case):
    assert client.post("/v1/match/score", json=payload(case)).status_code == 401
    bad = {"Authorization": "Bearer nope"}
    assert client.post("/v1/match/score", json=payload(case), headers=bad).status_code == 401


def test_every_route_but_health_answers_503_without_configured_token(model, case):
    from fastapi.testclient import TestClient
    from app.config import Settings
    from app.main import create_app
    c = TestClient(create_app(Settings(service_token=""), model=model))
    assert c.get("/health").status_code == 200
    assert c.post("/v1/match/score", json=payload(case), headers=AUTH).status_code == 503
    assert c.get("/v1/model", headers=AUTH).status_code == 503


def test_score_without_model_answers_503_so_the_backend_falls_back(client_without_model, case):
    r = client_without_model.post("/v1/match/score", json=payload(case), headers=AUTH)
    assert r.status_code == 503


def test_response_shape_ranks_and_bounds(client, case):
    out = client.post("/v1/match/score", json=payload(case), headers=AUTH).json()
    n = len(case["candidates"])
    assert len(out["scores"]) == n
    assert sorted(s["rank"] for s in out["scores"]) == list(range(1, n + 1))
    assert all(0.0 <= s["score"] <= 1.0 for s in out["scores"])
    best = min(out["scores"], key=lambda s: s["rank"])
    assert best["score"] == max(s["score"] for s in out["scores"])
    assert out["modelVersion"].startswith("team-match-lgbm-")


def test_camel_case_and_snake_case_are_both_accepted(client, case):
    snake = client.post("/v1/match/score", json=payload(case), headers=AUTH).json()
    camel_body = {
        "brief": {"slotRole": case["brief"]["slot_role"], "slotQuantity": case["brief"]["slot_quantity"],
                  "slotBudgetAmount": case["brief"]["slot_budget_amount"],
                  "roleRateRefMin": case["brief"]["role_rate_ref_min"],
                  "roleRateRefMax": case["brief"]["role_rate_ref_max"], "briefStyle": case["brief"]["brief_style"],
                  "brandIndustry": case["brief"]["brand_industry"],
                  "productionCategory": case["brief"]["production_category"],
                  "briefLocation": case["brief"]["brief_location"],
                  "briefLeadTimeDays": case["brief"]["brief_lead_time_days"],
                  "briefTimelineDays": case["brief"]["brief_timeline_days"],
                  "brandPastBookings": case["brief"]["brand_past_bookings"]},
        "candidates": [{"id": "c0", "creatorRatingAvg": case["candidates"][0]["creator_rating_avg"]}],
    }
    r = client.post("/v1/match/score", json=camel_body, headers=AUTH)
    assert r.status_code == 200 and len(r.json()["scores"]) == 1
    assert snake["scores"][0]["id"] == "c0"


def test_minimal_candidates_are_imputed_not_rejected(client, case):
    body = {"brief": {"slotRole": "PHOTOGRAPHER"}, "candidates": [{"id": "a"}, {"id": "b"}]}
    r = client.post("/v1/match/score", json=body, headers=AUTH)
    assert r.status_code == 200
    assert all(0.0 <= s["score"] <= 1.0 for s in r.json()["scores"])


def test_single_candidate_and_cold_start(client, case):
    c = copy.deepcopy(case["candidates"][0])
    c.update(creator_rating_avg=0, creator_rating_count=0, creator_experience_years=None)
    body = {"brief": case["brief"], "candidates": [dict(c, id="new")]}
    r = client.post("/v1/match/score", json=body, headers=AUTH)
    assert r.status_code == 200 and r.json()["scores"][0]["rank"] == 1


def test_unknown_categories_do_not_crash(client, case):
    brief = dict(case["brief"], slot_role="NEW_ROLE", brand_industry="MARS")
    cand = dict(case["candidates"][0], creator_country="ZZ", creator_tier="GOD", id="x")
    assert client.post("/v1/match/score", json={"brief": brief, "candidates": [cand]}, headers=AUTH).status_code == 200


@pytest.mark.parametrize("mutate", [
    lambda b: b.update(candidates=[]),
    lambda b: b.pop("brief"),
    lambda b: b["candidates"][0].update(creator_rating_avg=7),
    lambda b: b["candidates"][0].update(creator_quote="beaucoup"),
    lambda b: b["candidates"].append(dict(b["candidates"][0])),   # identifiant en double
    lambda b: b["candidates"][0].update(id=""),
])
def test_invalid_requests_are_422(client, case, mutate):
    body = payload(case)
    mutate(body)
    assert client.post("/v1/match/score", json=body, headers=AUTH).status_code == 422


def test_too_many_candidates_is_422(model, case):
    from fastapi.testclient import TestClient
    from app.config import Settings
    from app.main import create_app
    c = TestClient(create_app(Settings(service_token="t", max_candidates=3), model=model))
    body = {"brief": case["brief"], "candidates": [{"id": str(i)} for i in range(4)]}
    assert c.post("/v1/match/score", json=body, headers={"Authorization": "Bearer t"}).status_code == 422


def test_model_info_exposes_the_honest_verdict(client):
    out = client.get("/v1/model", headers=AUTH).json()
    assert out["variant"] == "B" and out["nFeatures"] == 42
    assert "SYNTH" in out["natureDonnees"].upper()
    assert out["verdictNotebook"] == "GARDER LE TRI CODÉ"
    assert any(not c["ok"] for c in out["criteresDecision"])


def test_corrupted_model_dir_means_no_model(tmp_path):
    from app.model import load_model
    assert load_model(str(tmp_path)) is None
    assert load_model("") is None
    (tmp_path / "feature_spec.json").write_text("{not json", encoding="utf-8")
    assert load_model(str(tmp_path)) is None
