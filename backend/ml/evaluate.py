"""Honest evaluation with 5-fold cross-validation (models are never tested on data they trained on).

Compares:  rules only  vs  ML only  vs  YasGuard local ensemble (rules + ML + link analyzer)
AND evaluates the Context Fusion behavioral model.
Writes a Markdown report to ../docs/evaluation.md, ready to paste into the poster.

Run:  uv run python -m ml.evaluate
"""
import time
from pathlib import Path

import numpy as np
from sklearn.metrics import accuracy_score, f1_score, precision_score, recall_score
from sklearn.model_selection import StratifiedKFold

from app.analyzers import rules, url_analyzer
from app.cascade import MEDIUM_THRESHOLD, combine_local_scores
from ml.pipeline import binary_pipeline, load_dataset, type_pipeline
from ml.train_fusion import train_and_evaluate as train_fusion

REPORT = Path(__file__).resolve().parents[2] / "docs" / "evaluation.md"


def rule_and_link_scores(texts):
    rule_s, link_s, safety = [], [], []
    for t in texts:
        r = rules.analyze(t)
        rule_s.append(r.score)
        link_s.append(max((url_analyzer.analyze(u).score for u in r.urls), default=0.0))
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
        ("YasGuard local ensemble (Tier 0+1)", ensemble, MEDIUM_THRESHOLD),
    ]

    # Measure inference speed of one prediction
    model = binary_pipeline().fit(df["text"], y)
    t0 = time.perf_counter()
    for t in df["text"]:
        model.predict_proba([t])
    ml_ms = (time.perf_counter() - t0) / len(df) * 1000

    # Cascade savings: how many messages skip Gemini (certain safe or certain scam)?
    resolved_locally = float(((ensemble < 0.25) | (ensemble > 0.82)).mean())

    # Evaluate Context Fusion model
    fusion = train_fusion()
    fcv = fusion["meta"]["cv_metrics"]

    lines = [
        "# YasGuard Evaluation Report (5-fold Cross-Validation)",
        "",
        "## 1. Text & Link Scam Detection (`KazScam` dataset)",
        "",
        f"Dataset: **{len(df)}** messages (scam {int(y.sum())}, legit {int((1 - y).sum())}); "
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
        "### F1 by language (YasGuard local ensemble)",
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
        f"- **Scam-type classification accuracy** (ML, scam messages only): "
        f"**{accuracy_score(type_true, type_pred):.2f}** across {len(set(type_true))} Kazakhstani scam categories.",
        f"- **Inference latency (local ML)**: **{ml_ms:.1f} ms** per message on CPU (5-fold CV took {train_time:.1f} s).",
        f"- **Cascade efficiency**: **{resolved_locally * 100:.0f}%** of messages are resolved locally without calling the cloud LLM (saving quota and keeping user text private).",
        "",
        "## 2. Context Fusion Behavioral Model (Call + Bank + OTP + Remote Access)",
        "",
        f"Evaluated with 5-fold cross-validation on **{fcv['n_sessions']}** realistic simulated Kazakhstani call sessions "
        "(including hard negatives such as family calls where the user opens Kaspi).",
        "",
        "| Model | Precision | Recall | F1 | False-alarm rate | Runs on-device? |",
        "|---|---|---|---|---|---|",
        f"| Context Fusion Logistic Regression | {fcv['precision']:.2f} | {fcv['recall']:.2f} | "
        f"{fcv['f1']:.2f} | {fcv['fpr']:.2f} | Yes (`fusion_weights.json`, < 1 ms) |",
        "",
        "> **Honesty note (Infomatrix Responsible AI):** `KazScam` is a curated seed dataset and Context Fusion "
        "uses a simulated behavioral benchmark (to avoid invading privacy by recording real users' calls). "
        "Report these numbers together with dataset sizes during the jury defense.",
    ]
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    print(f"\nSaved to {REPORT}")

    print("\nMistakes of the text ensemble:")
    pred = (ensemble >= MEDIUM_THRESHOLD).astype(int)
    for i in np.where(pred != y)[0]:
        kind = "MISSED SCAM" if y[i] == 1 else "FALSE ALARM"
        print(f"  [{kind}] score={ensemble[i]:.2f} rules={rule_s[i]:.2f} ml={ml_s[i]:.2f} :: {df['text'][i][:100]}")


if __name__ == "__main__":
    main()
