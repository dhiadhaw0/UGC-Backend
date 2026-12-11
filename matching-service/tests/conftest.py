import json
import pathlib

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import create_app
from app.model import load_model

ROOT = pathlib.Path(__file__).resolve().parents[1]
MODEL_DIR = str(ROOT / "artifacts" / "team_matching_model")
TOKEN = "test-service-token"
AUTH = {"Authorization": f"Bearer {TOKEN}"}


@pytest.fixture(scope="session")
def model():
    loaded = load_model(MODEL_DIR)
    assert loaded is not None, "the packaged model must load"
    return loaded


@pytest.fixture(scope="session")
def golden():
    return json.loads((ROOT / "tests" / "data" / "golden_cases.json").read_text(encoding="utf-8"))


@pytest.fixture
def client(model):
    return TestClient(create_app(Settings(service_token=TOKEN, model_dir=MODEL_DIR), model=model))


@pytest.fixture
def client_without_model():
    return TestClient(create_app(Settings(service_token=TOKEN, model_dir=str(ROOT / "nope")), model=None))


def payload(case, with_ids=True):
    """Corps de requête d'un cas d'or (les candidats reçoivent un identifiant c0, c1…)."""
    return {"brief": case["brief"],
            "candidates": [dict(c, id=f"c{i}") for i, c in enumerate(case["candidates"])]}
