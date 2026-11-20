import copy

from .conftest import AUTH, contract


# ---------------------------------------------------------------- prévision de vues

def test_the_contract_example_predicts_views_exactly(client):
    response = client.post("/v1/predict/views", json=contract("views-request.json"), headers=AUTH)
    assert response.status_code == 200
    assert response.json() == contract("views-response.json")


def test_views_follow_category_and_reliability(client):
    base = contract("views-request.json")

    def predict(**changes):
        request = copy.deepcopy(base)
        request["creator"].update(changes)
        return client.post("/v1/predict/views", json=request, headers=AUTH).json()

    assert predict()["views"] == 22_000  # catégorie correspondante : × 1,1
    assert predict(categories=["food"])["views"] == 18_000  # × 0,9
    assert predict(categories=[])["views"] == 20_000  # inconnue : × 1,0
    assert predict(categories=[], reliabilityScore=60.0)["views"] == 12_000  # × 0,6
    assert predict(categories=[], reliabilityScore=0.0)["views"] == 10_000  # plancher de l'indice : 0,5
    result = predict(categories=[], avgViews=0)
    assert (result["views"], result["low"], result["high"]) == (0, 0, 0)
    interval = predict()
    assert interval["low"] < interval["views"] < interval["high"]


def test_the_batch_endpoint_predicts_every_creator_in_order(client):
    response = client.post("/v1/predict/views/batch", json=contract("views-batch-request.json"), headers=AUTH)
    assert response.status_code == 200
    assert response.json() == contract("views-batch-response.json")


def test_the_batch_gives_the_same_numbers_as_single_predictions(client):
    request = contract("views-batch-request.json")
    batch = client.post("/v1/predict/views/batch", json=request, headers=AUTH).json()["views"]
    for creator, estimate in zip(request["creators"], batch):
        single = client.post("/v1/predict/views", json={"context": request["context"], "creator": creator}, headers=AUTH).json()
        assert estimate["id"] == creator["id"]
        assert (estimate["views"], estimate["low"], estimate["high"]) == (single["views"], single["low"], single["high"])


def test_the_batch_is_authenticated_and_bounded(client):
    request = contract("views-batch-request.json")
    assert client.post("/v1/predict/views/batch", json=request).status_code == 401
    request["creators"] = [request["creators"][0]] * 501
    assert client.post("/v1/predict/views/batch", json=request, headers=AUTH).status_code == 422
    request["creators"] = []
    assert client.post("/v1/predict/views/batch", json=request, headers=AUTH).json()["views"] == []


# ---------------------------------------------------------------- optimisation

def test_the_contract_example_selects_the_best_team_within_the_constraints(client):
    response = client.post("/v1/shortlist/optimize", json=contract("optimize-request.json"), headers=AUTH)
    assert response.status_code == 200
    body = response.json()
    assert sorted(body["selected"]) == ["a", "b", "c"]
    assert body["totalPrice"] == 250.0
    assert body["totalReach"] == 55_000
    assert body["reachMet"] is True
    assert body["status"] == "OPTIMAL"


def test_the_optimization_answer_matches_the_contract_file(client):
    response = client.post("/v1/shortlist/optimize", json=contract("optimize-request.json"), headers=AUTH)
    assert response.json() == contract("optimize-response.json")


def test_the_budget_is_never_exceeded(client):
    request = contract("optimize-request.json")
    request["budget"] = 200.0
    request["targetReach"] = None
    body = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    assert body["totalPrice"] <= 200.0
    assert len(body["selected"]) == 3
    assert "a" in body["selected"]  # le meilleur score reste choisi


def test_the_tier_cap_is_respected(client):
    request = contract("optimize-request.json")
    request["targetReach"] = None
    request["budget"] = 1000.0
    request["maxPerTier"] = {"MICRO": 1}
    body = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    assert sum(1 for i in body["selected"] if i in ("a", "b")) == 1


def test_an_unreachable_target_still_returns_the_best_team(client):
    request = contract("optimize-request.json")
    request["targetReach"] = 10_000_000
    body = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    assert body["reachMet"] is False
    assert body["status"] == "REACH_NOT_MET"
    assert len(body["selected"]) == 3


def test_fewer_candidates_than_requested_gives_a_partial_team(client):
    request = contract("optimize-request.json")
    request["count"] = 10
    request["targetReach"] = None
    body = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    assert body["status"] == "PARTIAL"
    assert len(body["selected"]) <= 4
    assert body["totalPrice"] <= 250.0


def test_nothing_fits_a_tiny_budget(client):
    request = contract("optimize-request.json")
    request["budget"] = 1.0
    request["targetReach"] = None
    body = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    assert body["status"] == "INFEASIBLE"
    assert body["selected"] == []


def test_invalid_requests_are_rejected(client):
    request = contract("optimize-request.json")
    duplicated = copy.deepcopy(request)
    duplicated["candidates"].append(dict(duplicated["candidates"][0]))
    assert client.post("/v1/shortlist/optimize", json=duplicated, headers=AUTH).status_code == 422
    for field, value in (("budget", 0), ("count", 0), ("count", 121)):
        broken = copy.deepcopy(request)
        broken[field] = value
        assert client.post("/v1/shortlist/optimize", json=broken, headers=AUTH).status_code == 422
    broken = copy.deepcopy(request)
    broken["candidates"][0]["score"] = 1.5
    assert client.post("/v1/shortlist/optimize", json=broken, headers=AUTH).status_code == 422


def test_the_optimizer_is_deterministic(client):
    request = contract("optimize-request.json")
    first = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    second = client.post("/v1/shortlist/optimize", json=request, headers=AUTH).json()
    assert first == second
