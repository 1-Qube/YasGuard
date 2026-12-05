"""Shared code for training and evaluation: loading the dataset and building the ML pipelines."""
from pathlib import Path

import pandas as pd
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import FeatureUnion, Pipeline

DATA_DIR = Path(__file__).resolve().parent.parent / "data"


def load_dataset() -> pd.DataFrame:
    """Load every data/kazscam_*.csv file (the seed set + any reviewed extra files)."""
    frames = [pd.read_csv(p) for p in sorted(DATA_DIR.glob("kazscam_*.csv"))]
    df = pd.concat(frames, ignore_index=True)
    df["text"] = df["text"].astype(str).str.strip()
    df = df.drop_duplicates(subset="text").reset_index(drop=True)
    df["y"] = (df["label"] == "scam").astype(int)
    return df


def _features() -> FeatureUnion:
    return FeatureUnion([
        # character pieces of 2-5 letters: robust to Kazakh/Russian endings, typos, code-switching
        ("chars", TfidfVectorizer(analyzer="char_wb", ngram_range=(2, 5), lowercase=True,
                                  sublinear_tf=True, min_df=1)),
        # whole words and word pairs: "безопасный счёт", "продиктуйте код"
        ("words", TfidfVectorizer(analyzer="word", ngram_range=(1, 2), lowercase=True,
                                  sublinear_tf=True, token_pattern=r"(?u)\b\w+\b")),
    ])


def binary_pipeline() -> Pipeline:
    """Scam vs legit."""
    return Pipeline([
        ("features", _features()),
        ("clf", LogisticRegression(C=10, class_weight="balanced", max_iter=2000)),
    ])


def type_pipeline() -> Pipeline:
    """Which kind of scam (trained only on scam examples)."""
    return Pipeline([
        ("features", _features()),
        ("clf", LogisticRegression(C=10, class_weight="balanced", max_iter=2000)),
    ])
