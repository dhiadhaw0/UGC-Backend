import copy

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import create_app
from app.scoring import FormulaModel, components, formula, round4
from app.schemas import CreatorFeatures, ScoreContext

from .conftest import AUTH, contract


def test_the_contract_example_is_scored_exactly(client):
    response = client.post("/v1/score", json=contract("score-request.json"), headers=AUTH)
    assert response.status_code == 200
    assert response.json() == contract("score-response.json")


def test_every_score_and_component_is_within_zero_and_one(client):
    request = contract("score-request.json")
    extreme = copy.deepcopy(request["creators"][0])
    extreme.update(id="x", engagementRate=1.0, performanceScore=100.0, reliabilityScore=100.0, ratingCount=10_000,
                   audienceGeo={"FR": 1.0, "BE": 1.0})
    zero = copy.deepcopy(request["creators"][0])
    zero.update(id="z", categories=["food"], toneTags=["serious"], audienceGeo={"BE": 1.0}, engagementRate=0.0,
                performanceScore=0.0, reliabilityScore=0.0, ratingCount=0)
    request["creators"] = [extreme, zero]
    scores = client.post("/v1/score", json=request, headers=AUTH).json()["scores"]
    for s in scores:
        assert 0.0 <= s["score"] <= 1.0
        for value in s["components"].values():
            assert 0.0 <= value <= 1.0
    assert scores[0]["score"] > scores[1]["score"]


def test_weights_add_up_to_one():
    comp = components(ScoreContext(category="a", tone="b", countries=["FR"]), CreatorFeatures(
        id="1", categories=["a"], tone_tags=["b"], audience_geo={"FR": 1.0}, engagement_rate=0.1,
        performance_score=100, reliability_score=100, rating_count=10))
    assert formula(comp) == 1.0


def test_rounding_is_half_up_like_the_java_backend():
    assert round4(0.12345) == 0.1235  # Python round() donnerait 0.1234 (arrondi bancaire / flottant)
    assert round4(0.5) == 0.5


def test_unknown_information_is_neutral():
    comp = components(ScoreContext(category="beauty", tone="fun", countries=["FR"]), CreatorFeatures(id="1"))
    assert (comp.category, comp.style, comp.audience) == (0.5, 0.5, 0.5)


def test_an_empty_list_is_valid(client):
    request = contract("score-request.json")
    request["creators"] = []
    assert client.post("/v1/score", json=request, headers=AUTH).json()["scores"] == []


def test_at_most_200_creators_per_call(client):
    request = contract("score-request.json")
    request["creators"] = [dict(request["creators"][0], id=str(i)) for i in range(200)]
    assert client.post("/v1/score", json=request, headers=AUTH).status_code == 200
    request["creators"].append(dict(request["creators"][0], id="201"))
    assert client.post("/v1/score", json=request, headers=AUTH).status_code == 422


@pytest.mark.parametrize("field,value", [("engagementRate", 2.0), ("reliabilityScore", -1.0), ("ratingCount", -3),
                                         ("ratingAvg", 9.0), ("avgViews", -1)])
def test_invalid_features_are_rejected(client, field, value):
    request = contract("score-request.json")
    request["creators"][0][field] = value
    assert client.post("/v1/score", json=request, headers=AUTH).status_code == 422


def test_the_service_requires_the_shared_token(client):
    body = contract("score-request.json")
    assert client.post("/v1/score", json=body).status_code == 401
    assert client.post("/v1/score", json=body, headers={"Authorization": "Bearer nope"}).status_code == 401
    assert client.post("/v1/score", json=body, headers={"Authorization": "test-service-token"}).status_code == 401
    assert client.get("/health").status_code == 200  # la sonde de santé reste publique


def test_without_a_configured_token_every_endpoint_but_health_is_closed():
    open_app = TestClient(create_app(Settings(service_token=""), model=FormulaModel()))
    assert open_app.post("/v1/score", json=contract("score-request.json"), headers=AUTH).status_code == 503
    assert open_app.get("/health").status_code == 200


def test_health_reports_the_model_and_the_brief_backend(client, client_without_llm):
    assert client.get("/health").json() == {"status": "UP", "model": "formula-v1", "briefBackend": "llm"}
    assert client_without_llm.get("/health").json()["briefBackend"] == "unavailable"


def test_the_formula_model_is_deterministic():
    request = contract("score-request.json")
    from app.schemas import ScoreRequest
    parsed = ScoreRequest.model_validate(request)
    assert FormulaModel().score(parsed.context, parsed.creators) == FormulaModel().score(parsed.context, parsed.creators)
