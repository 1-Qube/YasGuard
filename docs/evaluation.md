# YasGuard Evaluation Report (5-fold Cross-Validation)

## 1. Text & Link Scam Detection (`KazScam` dataset)

Dataset: **274** messages (scam 137, legit 137); languages `{'ru': 171, 'kk': 71, 'mix': 32}`. Ensemble warning threshold = `0.48`.

| System | Precision | Recall | F1 | False-alarm rate |
|---|---|---|---|---|
| Rules only (Tier 0) | 1.00 | 0.57 | 0.73 | 0.00 |
| ML model only (Tier 1) | 0.92 | 0.99 | 0.95 | 0.09 |
| YasGuard local ensemble (Tier 0+1) | 0.96 | 1.00 | 0.98 | 0.04 |

### F1 by language (YasGuard local ensemble)

| Language | Samples | Precision | Recall | F1 | False-alarm rate |
|---|---|---|---|---|---|
| `kk` | 71 | 1.00 | 1.00 | 1.00 | 0.00 |
| `mix` | 32 | 0.94 | 1.00 | 0.97 | 0.06 |
| `ru` | 171 | 0.96 | 1.00 | 0.98 | 0.05 |

- **Scam-type classification accuracy** (ML, scam messages only): **0.61** across 12 Kazakhstani scam categories.
- **Inference latency (local ML)**: **1.2 ms** per message on CPU (5-fold CV took 1.9 s).
- **Cascade efficiency**: **77%** of messages are resolved locally without calling the cloud LLM (saving quota and keeping user text private).

## 2. Context Fusion Behavioral Model (Call + Bank + OTP + Remote Access)

Evaluated with 5-fold cross-validation on **1200** realistic simulated Kazakhstani call sessions (including hard negatives such as family calls where the user opens Kaspi).

| Model | Precision | Recall | F1 | False-alarm rate | Runs on-device? |
|---|---|---|---|---|---|
| Context Fusion Logistic Regression | 0.99 | 0.99 | 0.99 | 0.01 | Yes (`fusion_weights.json`, < 1 ms) |

> **Honesty note (Infomatrix Responsible AI):** `KazScam` is a curated seed dataset and Context Fusion uses a simulated behavioral benchmark (to avoid invading privacy by recording real users' calls). Report these numbers together with dataset sizes during the jury defense.
