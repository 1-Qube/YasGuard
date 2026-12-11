# Pause. Evaluation Report

## 1. Text & Link Scam Detection — 5-Fold Cross-Validation (`KazScam`)

Training corpus: **550** messages (scam 278, legit 272); languages `{'ru': 290, 'kk': 133, 'en': 72, 'mix': 55}`. Ensemble warning threshold = `0.48`.

| System | Precision | Recall | F1 | False-alarm rate |
|---|---|---|---|---|
| Rules only (Tier 0) | 0.97 | 0.54 | 0.69 | 0.02 |
| ML model only (Tier 1) | 0.95 | 0.99 | 0.97 | 0.05 |
| Pause. local ensemble (Tier 0+1) | 0.95 | 0.99 | 0.97 | 0.05 |

### F1 by language (5-fold CV, Pause. local ensemble)

| Language | Samples | Precision | Recall | F1 | False-alarm rate |
|---|---|---|---|---|---|
| `en` | 72 | 0.85 | 0.97 | 0.91 | 0.17 |
| `kk` | 133 | 0.96 | 1.00 | 0.98 | 0.05 |
| `mix` | 55 | 1.00 | 1.00 | 1.00 | 0.00 |
| `ru` | 290 | 0.97 | 0.98 | 0.97 | 0.03 |

- **12-class scam-type classification accuracy (5-fold CV)**: **0.82** across 12 Kazakhstani scam categories.
- **Inference latency (local ML)**: **8.1 ms** per message on CPU (5-fold CV took 13.2 s).
- **Cascade efficiency**: **85%** of messages resolve locally without calling Deep AI.

## 2. Strict Unseen Hold-Out Test Set (`holdout_test.csv`)

Evaluated on **80** completely unseen messages (scam 40, legit 40) that were **never** used during model training.

| System | Precision | Recall | F1 | False-alarm rate | 12-Class Scam-Type Acc |
|---|---|---|---|---|---|
| Pause. local ensemble (Tier 0+1) | 1.00 | 1.00 | 1.00 | 0.00 | 1.00 |

## 3. Context Fusion Behavioral Model (Call + Bank + OTP + Remote Access)

Evaluated with 5-fold cross-validation on **1200** simulated Kazakhstani call sessions (including hard negatives such as family calls where the user opens Kaspi).

| Model | Precision | Recall | F1 | False-alarm rate | Runs on-device? |
|---|---|---|---|---|---|
| Context Fusion Logistic Regression | 0.99 | 0.99 | 0.99 | 0.01 | Yes (`fusion_weights.json`, < 1 ms) |

> **Honesty note (Infomatrix Responsible AI):** `KazScam` is a curated Kazakhstani corpus and Context Fusion uses a simulated behavioral benchmark (to protect privacy by never harvesting real users' call telemetry). Always report these numbers alongside dataset sizes during the jury defense.
