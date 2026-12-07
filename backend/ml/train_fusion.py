"""Train the Context Fusion ML model on a realistic synthetic call-session benchmark.

Why synthetic? There is no public dataset of elderly phone-call + banking-app telemetry
(and collecting real telemetry would violate privacy). We document this transparently in
docs/model_card.md and docs/ai_disclosure.md.

Saves weights to:
  1. backend/models/fusion_weights.json
  2. android/app/src/main/assets/fusion_weights.json  (exact same ML model runs offline on Android!)

Run:  uv run python -m ml.train_fusion
"""
import json
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import f1_score, precision_score, recall_score
from sklearn.model_selection import StratifiedKFold

from app.analyzers.context_fusion import FEATURE_NAMES, FUSION_WEIGHTS_PATH, extract_features
from app.schemas import ContextEvent

ANDROID_ASSETS = (
    Path(__file__).resolve().parents[2]
    / "android" / "app" / "src" / "main" / "assets" / "fusion_weights.json"
)


def generate_sessions(n: int = 1200, seed: int = 42) -> tuple[np.ndarray, np.ndarray]:
    """Generate realistic legit & scam behavioral call sessions in Kazakhstan."""
    rng = np.random.default_rng(seed)
    rows: list[list[float]] = []
    labels: list[int] = []

    half = n // 2
    # --- LEGITIMATE SESSIONS (y = 0) ---
    for i in range(half):
        scenario = i % 6
        if scenario == 0:
            # Known contact (son/daughter) asks mom to send 5000 tg on Kaspi -> MUST be safe!
            ev = ContextEvent(
                unknown_caller=False,
                foreign_or_voip=bool(rng.random() < 0.3),
                call_duration_sec=int(rng.integers(30, 420)),
                bank_app_opened_during_call=bool(rng.random() < 0.8),
                bank_app_opened_after_call=bool(rng.random() < 0.3),
                otp_sms_arrived_during_call=bool(rng.random() < 0.4),
            )
        elif scenario == 1:
            # Normal call with known contact, no bank
            ev = ContextEvent(
                unknown_caller=False,
                foreign_or_voip=bool(rng.random() < 0.25),
                call_duration_sec=int(rng.integers(15, 600)),
            )
        elif scenario == 2:
            # Unknown caller: delivery courier, clinic, taxi -> no bank, no OTP, no AnyDesk
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.1),
                call_duration_sec=int(rng.integers(15, 180)),
                repeated_unknown_calls=int(rng.choice([0, 0, 1])),
            )
        elif scenario == 3:
            # Longer unknown call (e.g. customer support, doctor), still no bank/OTP/remote
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.15),
                call_duration_sec=int(rng.integers(180, 480)),
            )
        elif scenario == 4:
            # Grandson (in contacts) helps fix phone via TeamViewer/AnyDesk
            ev = ContextEvent(
                unknown_caller=False,
                call_duration_sec=int(rng.integers(60, 400)),
                remote_access_app_opened=True,
                remote_access_app_installed=bool(rng.random() < 0.2),
            )
        else:
            # No active call, user checks Kaspi after an unrelated short unknown call
            ev = ContextEvent(
                unknown_caller=True,
                call_duration_sec=int(rng.integers(5, 40)),
                bank_app_opened_after_call=bool(rng.random() < 0.25),
                otp_sms_arrived_during_call=bool(rng.random() < 0.08),
            )
        feats = extract_features(ev)
        rows.append([feats[k] for k in FEATURE_NAMES])
        labels.append(0)

    # --- SCAM SESSIONS (y = 1) ---
    for i in range(n - half):
        scenario = i % 5
        if scenario == 0:
            # Classic "Safe account": unknown/WhatsApp call + user opens Kaspi/Halyk during call
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.7),
                reported_number=bool(rng.random() < 0.25),
                call_duration_sec=int(rng.integers(90, 900)),
                bank_app_opened_during_call=True,
                otp_sms_arrived_during_call=bool(rng.random() < 0.65),
                repeated_unknown_calls=int(rng.choice([0, 1, 2])),
            )
        elif scenario == 1:
            # SMS code / eGov / Kcell SIM scam: unknown caller + OTP SMS arrives during call
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.5),
                reported_number=bool(rng.random() < 0.2),
                call_duration_sec=int(rng.integers(60, 450)),
                otp_sms_arrived_during_call=True,
                bank_app_opened_during_call=bool(rng.random() < 0.3),
            )
        elif scenario == 2:
            # Remote access scam: unknown caller tells victim to install/open AnyDesk/RustDesk
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.65),
                call_duration_sec=int(rng.integers(120, 800)),
                remote_access_app_opened=bool(rng.random() < 0.85),
                remote_access_app_installed=bool(rng.random() < 0.7),
                bank_app_opened_during_call=bool(rng.random() < 0.4),
            )
        elif scenario == 3:
            # "Relative in trouble" from a new unknown number -> hangs up -> user immediately opens Kaspi
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.4),
                reported_number=bool(rng.random() < 0.35),
                call_duration_sec=int(rng.integers(120, 600)),
                bank_app_opened_after_call=True,
                repeated_unknown_calls=int(rng.choice([1, 2, 3])),
            )
        else:
            # Reported scam number + suspicious behavior
            ev = ContextEvent(
                unknown_caller=True,
                foreign_or_voip=bool(rng.random() < 0.6),
                reported_number=True,
                call_duration_sec=int(rng.integers(45, 500)),
                bank_app_opened_during_call=bool(rng.random() < 0.5),
                bank_app_opened_after_call=bool(rng.random() < 0.5),
                otp_sms_arrived_during_call=bool(rng.random() < 0.5),
            )
        feats = extract_features(ev)
        rows.append([feats[k] for k in FEATURE_NAMES])
        labels.append(1)

    return np.array(rows, dtype=float), np.array(labels, dtype=int)


def train_and_evaluate() -> dict:
    X, y = generate_sessions()
    skf = StratifiedKFold(n_splits=5, shuffle=True, random_state=42)
    probs = np.zeros(len(y))
    for tr, te in skf.split(X, y):
        clf = LogisticRegression(C=1.5, max_iter=1000).fit(X[tr], y[tr])
        probs[te] = clf.predict_proba(X[te])[:, 1]

    pred = (probs >= 0.50).astype(int)
    cv = {
        "precision": round(float(precision_score(y, pred)), 4),
        "recall": round(float(recall_score(y, pred)), 4),
        "f1": round(float(f1_score(y, pred)), 4),
        "fpr": round(float(((pred == 1) & (y == 0)).sum() / max(1, (y == 0).sum())), 4),
        "n_sessions": int(len(y)),
    }

    full = LogisticRegression(C=1.5, max_iter=1000).fit(X, y)
    payload = {
        "intercept": round(float(full.intercept_[0]), 4),
        "weights": {name: round(float(w), 4) for name, w in zip(FEATURE_NAMES, full.coef_[0])},
        "thresholds": {"medium": 0.42, "high": 0.70},
        "meta": {
            "name": "context-fusion-logreg",
            "version": "0.1",
            "trained_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
            "data_source": "synthetic behavioral benchmark (1200 call sessions)",
            "cv_metrics": cv,
        },
    }

    FUSION_WEIGHTS_PATH.parent.mkdir(parents=True, exist_ok=True)
    FUSION_WEIGHTS_PATH.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    if (Path(__file__).resolve().parents[2] / "android").exists():
        ANDROID_ASSETS.parent.mkdir(parents=True, exist_ok=True)
        ANDROID_ASSETS.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    return payload


def main() -> None:
    payload = train_and_evaluate()
    print("Context Fusion 5-fold CV:", payload["meta"]["cv_metrics"])
    print("Learned weights:", payload["weights"])
    print("Saved to:", FUSION_WEIGHTS_PATH)
    print("Exported to Android:", ANDROID_ASSETS)


if __name__ == "__main__":
    main()
