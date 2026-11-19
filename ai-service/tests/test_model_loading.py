import joblib
import lightgbm as lgb
import numpy as np
import pytest

from app.schemas import CreatorFeatures, ScoreContext
from app.scoring import FEATURE_ORDER, FORMULA_VERSION, FormulaModel, LightGbmModel, load_model

CONTEXT = ScoreContext(category="beauty", tone="fun", countries=["FR"])
GOOD = CreatorFeatures(id="good", categories=["beauty"], tone_tags=["fun"], audience_geo={"FR": 0.9}, engagement_rate=0.1,
                       performance_score=90, reliability_score=100, rating_count=10)
BAD = CreatorFeatures(id="bad", categories=["food"], tone_tags=["serious"], audience_geo={"BE": 1.0}, engagement_rate=0.0,
                      performance_score=10, reliability_score=20, rating_count=0)


def train_artifacts(directory, features=None, version="2026-11-19"):
    rng = np.random.default_rng(7)
    x = rng.random((400, 6))
    weights = np.array([0.35, 0.25, 0.15, 0.15, 0.05, 0.05])
    y = x @ weights
    model = lgb.LGBMRegressor(n_estimators=60, min_child_samples=5, verbose=-1).fit(x, y)
    joblib.dump(model, directory / "lgbm_final.joblib")
    joblib.dump({"version": version, "features": features or FEATURE_ORDER}, directory / "meta.joblib")


def test_without_a_directory_the_formula_is_used():
    assert isinstance(load_model(None), FormulaModel)
    assert isinstance(load_model(""), FormulaModel)
    assert load_model("").version == FORMULA_VERSION


def test_missing_artifacts_fall_back_to_the_formula(tmp_path):
    assert isinstance(load_model(str(tmp_path)), FormulaModel)


def test_a_trained_model_is_loaded_and_ranks_like_the_formula(tmp_path):
    train_artifacts(tmp_path)
    model = load_model(str(tmp_path))
    assert isinstance(model, LightGbmModel)
    assert model.version == "2026-11-19"
    scores = {s.id: s for s in model.score(CONTEXT, [GOOD, BAD])}
    assert scores["good"].score > scores["bad"].score
    for s in scores.values():
        assert 0.0 <= s.score <= 1.0
    # la formule reste visible pour expliquer le score
    assert scores["good"].components.category == 1.0


def test_predictions_are_always_clipped_to_zero_one(tmp_path):
    class Wild:
        def predict(self, rows):
            return [5.0 if i % 2 == 0 else -3.0 for i in range(len(rows))]

    model = LightGbmModel(Wild(), "wild", FEATURE_ORDER)
    assert [s.score for s in model.score(CONTEXT, [GOOD, BAD])] == [1.0, 0.0]
    assert model.score(CONTEXT, []) == []


def test_unreadable_artifacts_never_stop_the_service(tmp_path):
    (tmp_path / "meta.joblib").write_bytes(b"not a pickle")
    (tmp_path / "lgbm_final.joblib").write_bytes(b"not a model")
    assert isinstance(load_model(str(tmp_path)), FormulaModel)


def test_an_unexpected_feature_set_falls_back_to_the_formula(tmp_path):
    train_artifacts(tmp_path, features=["category", "style"])
    assert isinstance(load_model(str(tmp_path)), FormulaModel)


@pytest.mark.parametrize("count", [0, 1, 200])
def test_batches_of_any_size_are_scored(tmp_path, count):
    train_artifacts(tmp_path)
    model = load_model(str(tmp_path))
    creators = [GOOD.model_copy(update={"id": str(i)}) for i in range(count)]
    assert len(model.score(CONTEXT, creators)) == count
