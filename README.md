# Pause. — AI Scam Safety for Elderly People in Kazakhstan

**Infomatrix Asia · AI Solutions Track** · *Take a breath. Check before you act.*

> **Current Status:** `v0.3-prototype` — Branded as **Pause.** with the 10-screen editorial UI (`DM Serif Display` + `Inter`, warm paper `#F8F3E7`, forest green `#192F25`, coral `#FF7F5C`, sage `#D9E6DA`) built into **both** the Web App (`http://localhost:8000/`) and the Android Kotlin/Compose app (`android/`), backed by our 3-tier AI cascade + `gemini-3.8-flash` + on-device Context Fusion ML. See the **[Production & Competition Readiness Checklist](#-what-needs-to-be-done-to-be-fully-ready-to-deploy-34-day-plan)** below for remaining steps before final deployment.

**Pause.** protects elderly citizens in Kazakhstan and Central Asia from phone, SMS, WhatsApp, and Telegram scams across **Kazakh, Russian, and English**.

---

## Why YasGuard Is Different

1. **Context Fusion during live calls (Zero Audio Recorded):** Android blocks third-party apps from reading live phone-call audio. YasGuard turns that constraint into an advantage: an **on-device ML model** (`fusion_weights.json`, < 1 ms) monitors the behavioral sequence — *unknown GSM/WhatsApp call + banking app opened (Kaspi, Halyk, Freedom, eGov) or remote-access app (AnyDesk, RustDesk) + SMS OTP arrival* — and triggers a full-screen red **STOP** alert with Kazakh/Russian voice readout and one-tap **Call Family**.
2. **3-Tier AI Cascade (Private, Fast, Free-Tier Friendly):**
   - **Tier 0 (On-device, < 1 ms):** Manipulation-tactic rules + Kazakh brand look-alike URL analyzer (`kaspi-verify.online`, `ka5pi.kz`, punycode).
   - **Tier 1 (Local ML, 1.2 ms):** Character + word n-gram TF-IDF + Logistic Regression trained on **KazScam** (274 Kazakhstani scam & legitimate messages in `ru`, `kk`, and `mix`).
   - **Tier 3 (Multimodal LLM):** Google Gemini (`gemini-3.8-flash` via `google-genai`) invoked only for uncertain text (~23% of traffic), screenshots, and voice notes — strictly **after** local PII redaction (`[CARD]`, `[IIN]`, `[PHONE]`, `[CODE]`).
3. **Elderly-First UX:** Huge high-contrast buttons, traffic-light verdicts (🟢 / 🟡 / 🔴), automatic Kazakh/Russian Text-to-Speech, Share-to-YasGuard from WhatsApp/Telegram, and 1-tap Family Guardian call/SOS.

---

## Quick Start

```powershell
# 1. Configure Gemini API key (optional — Tier 0+1 works fully offline)
copy backend\.env.example backend\.env
# Edit backend\.env and add GEMINI_API_KEY=... (never commit .env!)

# 2. Train both ML models & regenerate evaluation report
cd backend
uv sync --python 3.13
uv run python -m ml.train
uv run python -m ml.evaluate

# 3. Run automated tests (17 tests)
uv run pytest -q

# 4. Start API + Pause. Web App (open http://localhost:8000/)
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```

See [docs/demo_script.md](docs/demo_script.md) for running the Android app over USB (`adb reverse tcp:8000 tcp:8000`) and the 3-minute English Infomatrix pitch.

---

## Repository Structure

```
YasGuard/
├── backend/                  # Python 3.13 + FastAPI + scikit-learn + Gemini
│   ├── app/
│   │   ├── main.py           # REST API + Pause. 10-screen Web App at http://localhost:8000/
│   │   ├── cascade.py        # 3-tier AI cascade & score ensemble
│   │   ├── pii.py            # Personal data redactor (cards, IIN, phones, OTPs)
│   │   ├── analyzers/        # rules.py, url_analyzer.py, text_model.py, context_fusion.py, llm.py
│   │   └── static/index.html # Pause. editorial 10-screen interactive Web App
│   ├── data/kazscam_seed.csv # 274 Kazakh/Russian/mixed scam & legit messages
│   ├── ml/                   # train.py, train_fusion.py, evaluate.py
│   └── tests/                # 17 automated unit & API tests (pytest)
├── android/                  # Kotlin + Jetpack Compose Android 10+ app
│   └── app/src/main/
│       ├── assets/fusion_weights.json   # Exported Context Fusion ML weights
│       └── java/kz/yasguard/app/
│           ├── ml/           # OfflineRules.kt, ContextFusionEngine.kt
│           ├── guard/        # NotificationListener, CallScreeningService, GuardForegroundService
│           ├── data/         # Models.kt, ApiClient.kt, Prefs.kt
│           └── ui/           # MainActivity.kt, InterventionActivity.kt, SpeechHelper.kt
└── docs/
    ├── evaluation.md         # 5-fold cross-validation metrics (text + Context Fusion)
    ├── ai_disclosure.md      # Infomatrix Responsible AI disclosure
    ├── model_card.md         # ML model cards & limitations
    └── demo_script.md        # Setup instructions + 3-minute English jury pitch & Q&A
```

---

## 🚧 What Needs to Be Done to Be Fully Ready to Deploy (3–4 Day Plan)

This repo is currently **Prototype v0.2**. To turn it into a production-ready, competition-winning product that holds up under live demos and tough jury scrutiny, complete the checklist below in priority order:

### 1. Build, Device-Test & Cloud-Deploy (Must-Have — Days 1–2)
- [ ] **Compile and test the Android APK on a real Android 10+ phone:** Open `android/` in Android Studio, verify Gradle sync & Kotlin compilation, and fix any real-device quirks (especially Samsung OneUI / Xiaomi MIUI battery-killer settings and Android 13+ *"Allow restricted settings"* for sideloaded `NotificationListenerService`).
- [ ] **Deploy the FastAPI backend to HTTPS cloud hosting** (e.g. Railway, Render, or Fly.io with a `Dockerfile`) so the Android app works anywhere on mobile data/Wi-Fi without a laptop + USB cable.
- [ ] **Switch Android to HTTPS-only:** Once cloud HTTPS is live, point the default `backendUrl` in `Prefs.kt` to the production URL and change `android:usesCleartextTraffic="true"` to `"false"` in `AndroidManifest.xml`.
- [ ] **Harden API security & quotas:**
  - Rotate the Gemini API key and store it strictly in cloud secret variables.
  - Add per-device / per-IP rate limiting (e.g. `slowapi`) and an app token header so nobody can drain the free Gemini quota during the exhibition.
  - Restrict CORS origins (`allow_origins` in `main.py`) and validate uploaded image/audio file headers (magic bytes, not just MIME type).
- [ ] **Build the zero-install Telegram Bot (`@YasGuardBot`):** Connect `aiogram` to the exact same FastAPI backend so iOS users and Infomatrix booth visitors can forward scam texts, links, screenshots, and voice notes directly on Telegram without installing an APK.

### 2. Upgrade AI Accuracy, Dataset & Real Benchmarks (Must-Have — Days 2–3)
- [ ] **Expand `KazScam` dataset from 274 → 1,000+ samples** across all 12 Kazakhstani scam types and hard legitimate negatives (real family transfers, bank alerts, delivery SMS, clinic/akimat notifications).
- [ ] **Create a strictly held-out real test set (`kazscam_test.csv`)** that is NEVER used while tuning rules or weights, so reported precision/recall/F1 are 100% leak-free.
- [ ] **Improve 12-class scam-type accuracy** (currently `0.61` on 137 scam examples → target `> 0.85` with ~80–100 examples per class).
- [ ] **Benchmark Tier 3 (Gemini) & multimodal performance:** Evaluate 20+ real WhatsApp/SMS screenshots and 20+ Kazakh/Russian/mixed voice notes, logging accuracy, latency, and API cost per tier for the poster.
- [ ] **Upgrade Link Analyzer with live checks:** Follow redirect chains on shorteners (`bit.ly`, `clck.ru`) and check domain registration age via RDAP/WHOIS (brand-new domains < 30 days old are a major phishing signal).
- [ ] **Add a real database (PostgreSQL / SQLite)** for reported scam numbers, fake domains, and user feedback (`/v1/feedback`), replacing the local JSONL file.
- [ ] **Move Tier 1 text ML on-device on Android:** Export the TF-IDF + Logistic Regression vocabulary/weights to JSON/ONNX (same pattern as `fusion_weights.json`) so offline Android checks get full ML accuracy, not just Tier 0 regex rules.

### 3. Elderly UX Polish & Real-User Validation (High Impact — Days 3–4)
- [ ] **Guided Family Onboarding Wizard:** A 4-step setup screen inside the Android app so a son/daughter can configure a grandparent's phone in under 2 minutes (Notification Guard → Usage Access → Overlay → Call Screening → Family Guardian contact).
- [ ] **Automatic silent Family Guardian alerts:** When a high-risk STOP screen triggers, automatically alert the linked family member via Telegram Bot or Firebase Cloud Messaging (FCM) — not just a manual SMS button.
- [ ] **Check history & adaptive launcher icon:** Add a simple "Recent Checks" log and proper Android adaptive launcher icons (`mipmap-*`).
- [ ] **Verify Kazakh (`kk-KZ`) Text-to-Speech** on target Samsung/Xiaomi phones and provide a clear prompt if the user needs to install Google Speech Services Kazakh voice data.
- [ ] **Mini User Study (5–15 elderly participants):** Test with parents, grandparents, or relatives — measure task completion time, comprehension of verdicts, and trust, and include the results in the Infomatrix presentation.

### 4. Infomatrix Asia Exhibition & Defense Prep (Day 4)
- [ ] **Publish a signed Release APK** on GitHub Releases + QR code for judges to inspect/install.
- [ ] **Record a 60–90 second backup demo video** showing the live phone STOP intervention, WhatsApp notification warning, and Kazakh/Russian voice readout (safety net in case venue Wi-Fi drops).
- [ ] **Finalize English slides & exhibition poster** using the verified metrics in [docs/evaluation.md](docs/evaluation.md), [docs/model_card.md](docs/model_card.md), [docs/ai_disclosure.md](docs/ai_disclosure.md), and the pitch in [docs/demo_script.md](docs/demo_script.md).
