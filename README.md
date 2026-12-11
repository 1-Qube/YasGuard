# Pause. — Elderly-First AI Anti-Scam Companion

**Infomatrix Asia · AI Solutions Track** · *Take a breath. Check before you act.*

**Pause.** protects older adults in Kazakhstan and Central Asia from phone, SMS, WhatsApp, Telegram, and phishing scams across **Kazakh, Russian, and English** — including real-world Kazakh–Russian code-switched scripts impersonating Kaspi, Halyk, Freedom, and eGov.

- **Live Web App & Cloud API:** https://pause-api-production-5b5d3600.up.railway.app/
- **Installable Android APK (Google Drive):** [Download Pause.apk (24.6 MB, Android 10+)](https://drive.google.com/file/d/1RUs_s8FqMtR2G5zX7fEb0zUpfQ3xgVS1/view?usp=sharing)
- **Infomatrix Asia Documentation (8-page PDF):** [docs/Pause_Documentation_Infomatrix_Asia.pdf](docs/Pause_Documentation_Infomatrix_Asia.pdf)

---

## Key Capabilities

### 1. Calm, Elderly-First Design (PAUSE 1.2)
Built specifically for older eyes and high-stress moments — large editorial typography (`DM Serif Display` + `Inter`), high-contrast lavender/indigo/yellow palette, plain-language verdicts without technical clutter, automatic **Kazakh / Russian / English** voice read-aloud, and calm blame-free recovery checklists.

### 2. Hybrid 3-Tier AI Cascade & Two-Layer PII-Safe Cache
- **Local Privacy Guard (`pii.py`):** Automatically masks card numbers (`[CARD]`), Kazakh IINs (`[IIN]`), phone numbers (`[PHONE]`), and SMS confirmation codes (`[CODE]`) before any external check.
- **Two-Layer Verdict Cache (`cache.py` + SQLite):** Stores only SHA-256 hashes of PII-redacted text and Kazakhstani scam archetype fingerprints (never raw messages), resolving recurring scam patterns instantly with zero redundant cloud calls.
- **Tier 0 — Multilingual Rules & Link/Phone Guards (< 1 ms):** Detects urgency pressure, bank-security impersonation, remote-access app coaching (`AnyDesk` / `RustDesk`), look-alike domains (`kaspi-verify.online`, `ka5pi.kz`, punycode), and reported/foreign scam numbers.
- **Tier 1 — Custom Local ML (`1.2 ms` CPU):** Character + word n-gram TF-IDF + calibrated LinearSVC trained on **KazScam** (550 Kazakh, Russian, English, and mixed messages across 12 scam categories). **85%** of checks resolve locally without calling the cloud.
- **Tier 3 — Deep AI Multimodal Reasoning:** Invoked only for uncertain edge cases, chat screenshots (`/v1/analyze/image`), and voice notes/call recordings (`/v1/analyze/audio`) — strictly after PII redaction.

### 3. Opt-In Live Call Help (Zero Audio Recorded)
During a suspicious call on speakerphone, users can tap **Listen to a call live** (Web Speech API on web; native `SpeechRecognizer` in `LiveCallSpeechHelper.kt` on Android). **Pause.** analyzes live speech transcripts in real time without recording or saving audio, flashing **"Do not share."**, a word-for-word reply script to read aloud, and one-tap **Call family now**.

### 4. On-Device Context Fusion Guard (`0.99 F1`, `< 1 ms`)
Android blocks third-party apps from recording phone-call audio. **Pause.** turns that privacy boundary into an advantage: an on-device Logistic Regression model (`fusion_weights.json`) evaluates live behavioral context — *unknown/VoIP call + banking app (`Kaspi`, `Halyk`, `Freedom`, `eGov`) or remote-access app opened + SMS OTP arrival* — and triggers a full-screen **STOP · LIVE CALL** intervention with voice readout and one-tap family dialing.

---

## Verified Evaluation Metrics

Full methodology, per-language breakdowns, and honesty disclosures are documented in [docs/evaluation.md](docs/evaluation.md), [docs/model_card.md](docs/model_card.md), and [docs/ai_disclosure.md](docs/ai_disclosure.md).

| Evaluation Benchmark | Precision | Recall | F1 | False-Alarm Rate | Notes |
|---|---|---|---|---|---|
| **5-Fold Cross-Validation** (`KazScam`, 550 msgs) | `0.95` | `0.99` | **`0.97`** | `0.05` | `mix` 1.00 · `kk` 0.98 · `ru` 0.97 · `en` 0.91 (`1.2 ms` CPU) |
| **Strict Unseen Hold-Out** (`holdout_test.csv`, 80 msgs) | `1.00` | `1.00` | **`1.00`** | **`0.00`** | Never seen in training; `1.00` 12-class scam-type accuracy |
| **Context Fusion Behavioral ML** (1,200 sessions) | `0.99` | `0.99` | **`0.99`** | `0.01` | Runs 100% on-device (`fusion_weights.json`, `< 1 ms`) |
| **Automated Test Suite** (`pytest`) | — | — | — | — | **23 / 23** passing (API, cache, PII, Live Call Help, ML, guards) |

---

## API Overview

The live FastAPI backend serves both the PAUSE 1.2 Web App (`/`) and REST endpoints consumed by the Android app:

| Endpoint | Purpose |
|---|---|
| `GET /` | PAUSE 1.2 trilingual interactive Web App |
| `GET /health` | Service health & model readiness check |
| `POST /v1/analyze/text` | Hybrid 3-tier + cached scam analysis for SMS/WhatsApp/Telegram text |
| `POST /v1/analyze/url` | Look-alike Kazakhstani brand & phishing URL inspection |
| `POST /v1/analyze/phone` | Reported scam number, foreign prefix & official bank short-code check |
| `POST /v1/analyze/image` | Screenshot analysis for suspicious chats or payment requests |
| `POST /v1/analyze/audio` | Voice note & recorded call analysis |
| `POST /v1/analyze/call_live` | Real-time Live Call Help coaching, risk score & word-for-word reply scripts |
| `POST /v1/analyze/context` | Context Fusion ML scoring for live call + banking app + OTP signals |
| `POST /v1/feedback` | Privacy-safe false-positive / false-negative reporting |

---

## Repository Structure

```text
YasGuard/
├── backend/                          # Python 3.13 + FastAPI + scikit-learn + Deep AI
│   ├── app/
│   │   ├── main.py                   # REST API + PAUSE 1.2 Web App server
│   │   ├── cascade.py                # 3-tier AI cascade, score fusion & live call coaching
│   │   ├── cache.py                  # Two-layer PII-safe SHA-256 + archetype verdict cache
│   │   ├── db.py                     # SQLite store (verdict cache, feedback, reports)
│   │   ├── pii.py                    # Local PII redactor (cards, IINs, phones, SMS codes)
│   │   ├── explain.py                # Trilingual (EN/RU/KK) calm explanations & call scripts
│   │   ├── schemas.py                # Pydantic request/response models
│   │   ├── analyzers/                # rules.py, url_analyzer.py, phone_analyzer.py,
│   │   │                             # text_model.py, context_fusion.py, llm.py
│   │   └── static/index.html         # PAUSE 1.2 editorial Web App
│   ├── data/
│   │   ├── kazscam_seed.csv          # 550 Kazakh/Russian/English/mixed training messages
│   │   └── holdout_test.csv          # 80 strictly unseen hold-out evaluation messages
│   ├── ml/                           # train.py, train_fusion.py, evaluate.py
│   └── tests/                        # 23 automated unit & integration tests (pytest)
├── android/                          # Kotlin + Jetpack Compose (Android 10+)
│   └── app/src/main/
│       ├── assets/fusion_weights.json
│       └── java/kz/yasguard/app/
│           ├── ml/                   # OfflineRules.kt, ContextFusionEngine.kt
│           ├── guard/                # NotificationListener, CallScreeningService, GuardForegroundService
│           ├── data/                 # Models.kt, ApiClient.kt, Prefs.kt
│           └── ui/                   # MainActivity.kt, InterventionActivity.kt,
│                                     # LiveCallSpeechHelper.kt, SpeechHelper.kt, Theme.kt
├── .github/workflows/                # Automated Android APK build workflow
└── docs/
    ├── Pause_Documentation_Infomatrix_Asia.pdf  # 8-page Appendix 1 competition documentation
    ├── evaluation.md                 # Full CV, hold-out & Context Fusion benchmarks
    ├── ai_disclosure.md              # Responsible AI & privacy disclosure
    ├── model_card.md                 # ML model cards & known limitations
    └── demo_script.md                # Jury pitch guide & Q&A notes
```

---

## Quick Start

### Run the Backend & Web App Locally

```powershell
# 1. Optional: configure cloud Deep AI key in backend/.env
#    (See backend/.env.example — Tier 0 rules, Tier 1 ML & Context Fusion run fully offline!)
copy backend\.env.example backend\.env

# 2. Install dependencies, train ML models & reproduce evaluation metrics
cd backend
uv sync --python 3.13
uv run python -m ml.train
uv run python -m ml.train_fusion
uv run python -m ml.evaluate

# 3. Run all 23 automated tests
uv run pytest -q

# 4. Launch API + PAUSE 1.2 Web App at http://localhost:8000/
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```

### Install or Build the Android App

Download the ready-to-install APK directly from Google Drive:
- **[Download Pause.apk (Android 10+)](https://drive.google.com/file/d/1RUs_s8FqMtR2G5zX7fEb0zUpfQ3xgVS1/view?usp=sharing)**

Or open `android/` in Android Studio (JDK 17, Android SDK 34+) and build with Gradle:

```powershell
cd android
.\gradlew.bat assembleDebug
```

The Android app connects by default to the live HTTPS backend (`https://pause-api-production-5b5d3600.up.railway.app/`) and automatically falls back to on-device rules (`OfflineRules.kt`) and on-device Context Fusion ML (`ContextFusionEngine.kt`) when offline.

---

## Privacy & Responsible AI

- **Zero audio stored:** Live Call Help processes speech ephemerally in memory and never records or uploads phone calls.
- **PII redacted before cloud inference:** Bank card numbers, Kazakh IINs, phone numbers, and SMS confirmation codes are masked locally before any cloud reasoning.
- **Zero raw-text cache:** The verdict cache hashes normalized, redacted inputs and stores only risk verdicts and safe generic guidance.
- **Transparent benchmarks:** `KazScam` is a curated Kazakhstani corpus and Context Fusion uses a privacy-preserving simulated behavioral benchmark — documented transparently in [docs/ai_disclosure.md](docs/ai_disclosure.md).
