"""Honest evaluation:
  1. 5-fold Cross-Validation on KazScam (kazscam_*.csv)
  2. Strict Unseen Hold-Out Test Set (holdout_test.csv — NEVER seen during training!)
  3. 5-fold Cross-Validation on Context Fusion behavioral benchmark (1,200 sessions)

Writes a Markdown report to ../docs/evaluation.md, ready for your Infomatrix Asia poster.

Run:  uv run python -m ml.evaluate
"""
import time
from pathlib import Path

import numpy as np
import pandas as pd
from sklearn.metrics import accuracy_score, f1_score, precision_score, recall_score
from sklearn.model_selection import StratifiedKFold

from app.analyzers import rules, url_analyzer
from app.cascade import MEDIUM_THRESHOLD, combine_local_scores
from ml.pipeline import DATA_DIR, binary_pipeline, load_dataset, type_pipeline
from ml.train_fusion import train_and_evaluate as train_fusion

REPORT = Path(__file__).resolve().parents[2] / "docs" / "evaluation.md"
HOLDOUT = DATA_DIR / "holdout_test.csv"


def rule_and_link_scores(texts):
    rule_s, link_s, safety = [], [], []
    for t in texts:
        r = rules.analyze(t)
        rule_s.append(r.score)
        link_s.append(max((url_analyzer.analyze(u, live=False).score for u in r.urls), default=0.0))
        safety.append(r.safety_phrase)
    return np.array(rule_s), np.array(link_s), np.array(safety, dtype=bool)


def metrics(y, pred):
    return {
        "precision": precision_score(y, pred, zero_division=0),
        "recall": recall_score(y, pred, zero_division=0),
        "f1": f1_score(y, pred, zero_division=0),
        "fpr": float(((pred == 1) & (y == 0)).sum() / max(1, (y == 0).sum())),
    }


def main() -> None:
    df = load_dataset()
    y = df["y"].to_numpy()
    rule_s, link_s, safety = rule_and_link_scores(df["text"])

    ml_s = np.zeros(len(df))
    type_true, type_pred = [], []
    skf = StratifiedKFold(n_splits=5, shuffle=True, random_state=42)
    t0 = time.perf_counter()
    for train_idx, test_idx in skf.split(df["text"], y):
        train, test = df.iloc[train_idx], df.iloc[test_idx]
        model = binary_pipeline().fit(train["text"], train["y"])
        ml_s[test_idx] = model.predict_proba(test["text"])[:, 1]

        tr_scam, te_scam = train[train.y == 1], test[test.y == 1]
        tmodel = type_pipeline().fit(tr_scam["text"], tr_scam["scam_type"])
        type_true += te_scam["scam_type"].tolist()
        type_pred += tmodel.predict(te_scam["text"]).tolist()
    train_time = time.perf_counter() - t0

    ensemble = np.array([
        combine_local_scores(float(ml_s[i]), float(rule_s[i]), float(link_s[i]), bool(safety[i]))
        for i in range(len(df))
    ])

    systems = [
        ("Rules only (Tier 0)", rule_s, MEDIUM_THRESHOLD),
        ("ML model only (Tier 1)", ml_s, 0.50),
        ("Pause. local ensemble (Tier 0+1)", ensemble, MEDIUM_THRESHOLD),
    ]

    # Full-trained models for speed measurement and strict unseen hold-out test
    full_bin = binary_pipeline().fit(df["text"], y)
    full_scams = df[df.y == 1]
    full_type = type_pipeline().fit(full_scams["text"], full_scams["scam_type"])

    t0 = time.perf_counter()
    for t in df["text"]:
        full_bin.predict_proba([t])
    ml_ms = (time.perf_counter() - t0) / len(df) * 1000

    resolved_locally = float(((ensemble < 0.25) | (ensemble > 0.82)).mean())

    # Strict unseen hold-out test set evaluation
    holdout_lines: list[str] = []
    if HOLDOUT.exists():
        hdf = pd.read_csv(HOLDOUT)
        hdf["text"] = hdf["text"].astype(str).str.strip()
        hy = (hdf["label"] == "scam").astype(int).to_numpy()
        hr, hl, hs = rule_and_link_scores(hdf["text"])
        hml = full_bin.predict_proba(hdf["text"])[:, 1]
        hens = np.array([
            combine_local_scores(float(hml[i]), float(hr[i]), float(hl[i]), bool(hs[i]))
            for i in range(len(hdf))
        ])
        hm = metrics(hy, (hens >= MEDIUM_THRESHOLD).astype(int))
        h_scams = hdf[hy == 1]
        h_type_acc = accuracy_score(h_scams["scam_type"], full_type.predict(h_scams["text"]))
        holdout_lines = [
            "",
            "## 2. Strict Unseen Hold-Out Test Set (`holdout_test.csv`)",
            "",
            f"Evaluated on **{len(hdf)}** completely unseen messages (scam {int(hy.sum())}, legit {int((1 - hy).sum())}) "
            "that were **never** used during model training.",
            "",
            "| System | Precision | Recall | F1 | False-alarm rate | 12-Class Scam-Type Acc |",
            "|---|---|---|---|---|---|",
            f"| Pause. local ensemble (Tier 0+1) | {hm['precision']:.2f} | {hm['recall']:.2f} | "
            f"{hm['f1']:.2f} | {hm['fpr']:.2f} | {h_type_acc:.2f} |",
        ]

    # Context Fusion 5-fold CV
    fusion = train_fusion()
    fcv = fusion["meta"]["cv_metrics"]

    lines = [
        "# Pause. Evaluation Report",
        "",
        "## 1. Text & Link Scam Detection — 5-Fold Cross-Validation (`KazScam`)",
        "",
        f"Training corpus: **{len(df)}** messages (scam {int(y.sum())}, legit {int((1 - y).sum())}); "
        f"languages `{df['lang'].value_counts().to_dict()}`. Ensemble warning threshold = `{MEDIUM_THRESHOLD}`.",
        "",
        "| System | Precision | Recall | F1 | False-alarm rate |",
        "|---|---|---|---|---|",
    ]
    for name, scores, thr in systems:
        m = metrics(y, (scores >= thr).astype(int))
        lines.append(f"| {name} | {m['precision']:.2f} | {m['recall']:.2f} | {m['f1']:.2f} | {m['fpr']:.2f} |")

    lines += [
        "",
        "### F1 by language (5-fold CV, Pause. local ensemble)",
        "",
        "| Language | Samples | Precision | Recall | F1 | False-alarm rate |",
        "|---|---|---|---|---|---|",
    ]
    for lang in sorted(df["lang"].unique()):
        mask = (df["lang"] == lang).to_numpy()
        m = metrics(y[mask], (ensemble[mask] >= MEDIUM_THRESHOLD).astype(int))
        lines.append(
            f"| `{lang}` | {int(mask.sum())} | {m['precision']:.2f} | {m['recall']:.2f} | "
            f"{m['f1']:.2f} | {m['fpr']:.2f} |"
        )

    lines += [
        "",
        f"- **12-class scam-type classification accuracy (5-fold CV)**: "
        f"**{accuracy_score(type_true, type_pred):.2f}** across {len(set(type_true))} Kazakhstani scam categories.",
        f"- **Inference latency (local ML)**: **{ml_ms:.1f} ms** per message on CPU (5-fold CV took {train_time:.1f} s).",
        f"- **Cascade efficiency**: **{resolved_locally * 100:.0f}%** of messages resolve locally without calling Deep AI.",
        *holdout_lines,
        "",
        "## 3. Context Fusion Behavioral Model (Call + Bank + OTP + Remote Access)",
        "",
        f"Evaluated with 5-fold cross-validation on **{fcv['n_sessions']}** simulated Kazakhstani call sessions "
        "(including hard negatives such as family calls where the user opens Kaspi).",
        "",
        "| Model | Precision | Recall | F1 | False-alarm rate | Runs on-device? |",
        "|---|---|---|---|---|---|",
        f"| Context Fusion Logistic Regression | {fcv['precision']:.2f} | {fcv['recall']:.2f} | "
        f"{fcv['f1']:.2f} | {fcv['fpr']:.2f} | Yes (`fusion_weights.json`, < 1 ms) |",
        "",
        "> **Honesty note (Infomatrix Responsible AI):** `KazScam` is a curated Kazakhstani corpus and Context Fusion "
        "uses a simulated behavioral benchmark (to protect privacy by never harvesting real users' call telemetry). "
        "Always report these numbers alongside dataset sizes during the jury defense.",
    ]
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    print(f"\nSaved to {REPORT}")


if __name__ == "__main__":
    main()
