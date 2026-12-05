"""Tier 1: our own machine-learning model trained on the KazScam dataset.

Model = TF-IDF on character n-grams + word n-grams -> Logistic Regression.
Character n-grams work well for Kazakh/Russian mixed text, typos and word endings.
The model file is created by:  uv run python -m ml.train
"""
from dataclasses import dataclass
from functools import lru_cache

import joblib

from app.config import MODEL_PATH
from app.schemas import ScamType


@dataclass
class MLResult:
    p_scam: float
    scam_type: ScamType
    type_confidence: float


@lru_cache(maxsize=1)
def _load():
    if not MODEL_PATH.exists():
        return None
    return joblib.load(MODEL_PATH)


def is_loaded() -> bool:
    return _load() is not None


def info() -> dict:
    bundle = _load()
    return bundle["meta"] if bundle else {}


def predict(text: str) -> MLResult | None:
    bundle = _load()
    if bundle is None:
        return None
    p_scam = float(bundle["binary"].predict_proba([text])[0][1])
    type_model = bundle["type"]
    probs = type_model.predict_proba([text])[0]
    best = int(probs.argmax())
    return MLResult(
        p_scam=round(p_scam, 4),
        scam_type=ScamType(type_model.classes_[best]),
        type_confidence=round(float(probs[best]), 4),
    )
