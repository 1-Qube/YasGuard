"""Train the YasGuard text model and save it to models/text_model.joblib.

Run:  uv run python -m ml.train
"""
from datetime import datetime, timezone

import joblib

from app.config import MODEL_PATH
from ml.pipeline import binary_pipeline, load_dataset, type_pipeline


def main() -> None:
    df = load_dataset()
    print(f"Dataset: {len(df)} messages  "
          f"(scam={int(df.y.sum())}, legit={int((1 - df.y).sum())})")
    print("By language:", df["lang"].value_counts().to_dict())

    binary = binary_pipeline().fit(df["text"], df["y"])
    scams = df[df.y == 1]
    type_model = type_pipeline().fit(scams["text"], scams["scam_type"])

    meta = {
        "name": "kazscam-tfidf-logreg",
        "version": "0.1",
        "trained_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "n_samples": int(len(df)),
        "n_scam": int(df.y.sum()),
        "languages": df["lang"].value_counts().to_dict(),
        "scam_types": sorted(scams["scam_type"].unique().tolist()),
    }
    MODEL_PATH.parent.mkdir(parents=True, exist_ok=True)
    joblib.dump({"binary": binary, "type": type_model, "meta": meta}, MODEL_PATH)
    print(f"Saved model to {MODEL_PATH}")


if __name__ == "__main__":
    main()
