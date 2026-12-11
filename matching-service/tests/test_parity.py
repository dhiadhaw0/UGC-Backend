"""Parité avec le notebook : mêmes scores (tolérance 1e-6) en appelant la bibliothèque, puis l'API HTTP."""
import numpy as np

from app import features as F
from tests.conftest import AUTH, payload


def test_golden_cases_exist(golden):
    assert len(golden["cases"]) >= 30
    assert golden["tolerance"] <= 1e-6
    assert golden["variant"] == "B"


def test_library_matches_notebook(model, golden):
    worst = 0.0
    for case in golden["cases"]:
        scores = model.score(case["brief"], case["candidates"])
        assert np.all((scores >= 0) & (scores <= 1))
        worst = max(worst, float(np.max(np.abs(scores - np.array(case["expected_scores"])))))
    assert worst <= 1e-6


def test_http_api_matches_notebook(client, golden):
    for case in golden["cases"]:
        body = client.post("/v1/match/score", json=payload(case), headers=AUTH)
        assert body.status_code == 200, body.text
        out = body.json()
        got = np.array([s["score"] for s in out["scores"]])
        assert np.max(np.abs(got - np.array(case["expected_scores"]))) <= 1e-6
        assert [s["id"] for s in out["scores"]] == [f"c{i}" for i in range(len(case["candidates"]))]


def test_feature_spec_matches_features_module(model):
    assert model.spec["features"][model.variant] == F.FEATURES[model.variant]
    assert model.booster.num_feature() == len(F.FEATURES[model.variant])
