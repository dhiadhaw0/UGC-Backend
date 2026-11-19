import json
import pathlib

import pytest
from fastapi.testclient import TestClient

from app.brief import BriefGenerationError, to_response
from app.config import Settings
from app.main import create_app
from app.scoring import FormulaModel

CONTRACTS = pathlib.Path(__file__).resolve().parents[2] / "contracts"
TOKEN = "test-service-token"
AUTH = {"Authorization": f"Bearer {TOKEN}"}


def contract(name: str) -> dict:
    return json.loads((CONTRACTS / name).read_text(encoding="utf-8"))


class FakeLlm:
    """LLM factice : renvoie l'exemple du contrat, ou échoue à la demande."""
    model_version = "fake-llm"

    def __init__(self, fail: bool = False):
        self.fail = fail
        self.requests = []

    def generate(self, request):
        self.requests.append(request)
        if self.fail:
            raise BriefGenerationError("boom")
        sample = contract("brief-response.json")
        sample.pop("modelVersion")
        return to_response(sample, self.model_version)


@pytest.fixture
def llm():
    return FakeLlm()


@pytest.fixture
def client(llm):
    app = create_app(Settings(service_token=TOKEN), model=FormulaModel(), brief_llm=llm)
    return TestClient(app)


@pytest.fixture
def client_without_llm():
    return TestClient(create_app(Settings(service_token=TOKEN), model=FormulaModel()))
