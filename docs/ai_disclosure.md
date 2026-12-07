# Pause. — Responsible AI Disclosure (Infomatrix Asia)

This document follows the Infomatrix Asia **Responsible & Transparent AI** guidelines. It lists every AI model, dataset, external API, privacy safeguard, and limitation in **Pause.** *(repository: YasGuard)*.

---

## 1. AI Models & APIs Used

| Tier | Component | Model / Technology | Where it runs | Purpose |
|---|---|---|---|---|
| **Tier 0** | Manipulation-tactic rules & Kazakh brand URL analyzer | Regex tactics + look-alike domain features (`rules.py`, `url_analyzer.py`, `OfflineRules.kt`) | On-device (Android) & Backend | Instant offline detection of known scam tactics and fake KZ domains (`kaspi-verify.online`, `ka5pi.kz`) |
| **Tier 1a** | Text scam & scam-type classifier | Character n-gram (2–5) + Word n-gram (1–2) TF-IDF + Logistic Regression (`scikit-learn`), trained on `KazScam` | Backend CPU (1.2 ms/message) | Handles Russian, Kazakh, and mixed code-switching text, typos, and inflected word endings |
| **Tier 1b** | Context Fusion behavioral model | Logistic Regression over 13 behavioral features & interactions (`train_fusion.py` → `fusion_weights.json`) | **On-device Android** (< 1 ms) & Backend | Detects coerced transfers during live calls (unknown call + Kaspi/Halyk + SMS OTP + AnyDesk) **without recording call audio** |
| **Tier 3** | Multimodal & hard-case reasoner | Google Gemini API (`gemini-3.8-flash`, free tier) via `google-genai` SDK | Google Cloud API | Only invoked for ambiguous messages (~23% of text traffic), screenshots, and voice notes/call recordings |

---

## 2. How the LLM Is Constrained (Never a "Black Box Wrapper")

1. **Cascade gating:** 77% of text messages are resolved locally at Tier 0–1 without calling Gemini. This protects privacy and respects free-tier rate limits.
2. **Mandatory PII redaction (`backend/app/pii.py`):** Before any text leaves the server for Gemini, card numbers (`[CARD]`), 12-digit IINs (`[IIN]`), phone numbers (`[PHONE]`), emails (`[EMAIL]`), and SMS codes (`[CODE]`) are masked.
3. **Structured JSON output (`LlmVerdict`):** Gemini is constrained to a strict Pydantic JSON schema at `temperature = 0.1` with explicit Kazakhstani scam categories and legitimate-message counterexamples.
4. **Ensemble override:** Gemini is never the sole decider. Its probability is mathematically blended with our local rules, link analyzer, and trained ML classifier (`cascade.py`), and if the API is unreachable or out of quota, YasGuard degrades gracefully to Tier 0–1.

---

## 3. Privacy & Ethics Design

- **Zero live call audio recording:** Android restricts third-party call audio capture for user privacy. Rather than attempting unsafe workarounds, YasGuard's Context Fusion engine inspects only call metadata (unknown vs. saved contact) + sensitive app launches (`UsageStatsManager`) + OTP notification arrival.
- **Zero audio/screenshot retention:** Uploaded screenshots and voice recordings are analyzed in memory and never saved to disk.
- **Human-in-the-loop:**
  - Every alert offers one-tap contact with a trusted family guardian (phone call or SOS SMS).
  - Users can dismiss false alarms ("I know this person") and report incorrect verdicts (`POST /v1/feedback`, stored only after PII redaction).
- **Free-tier API notice:** On the Gemini free tier, Google may use submitted prompts to improve its models. YasGuard mitigates this via local-first filtering and PII redaction; a production deployment would use a paid zero-data-retention tier or self-hosted **ISSAI KazLLM-8B** in Kazakhstan to align with the Law of the Republic of Kazakhstan on Personal Data.

---

## 4. Datasets & Provenance

- **`KazScam` (`backend/data/kazscam_seed.csv`):** 274 hand-curated Kazakhstani messages (137 scams across 12 local schemes, 137 legitimate messages including hard negatives like real Kaspi/Halyk OTPs and police anti-scam warnings) in Russian (171), Kazakh (71), and mixed code-switching (32). Based on publicly reported schemes from Kazakhstan's Ministry of Internal Affairs, National Bank Anti-Fraud Center, and common daily messages. No private personal data of real victims was collected.
- **Context Fusion behavioral benchmark (`backend/ml/train_fusion.py`):** 1,200 reproducible simulated call sessions (600 legitimate including family calls where Kaspi is opened; 600 scam patterns). Synthetic data was chosen deliberately so no real elderly users' phone telemetry was harvested.

---

## 5. Development Assistance Disclosure

AI coding assistance was used during engineering to accelerate scaffolding, Kotlin/FastAPI code generation, and unit-test authoring. All architectural decisions (targeting Kazakhstan's WhatsApp/Telegram shift, pivoting from blocked call audio to Context Fusion, designing the elderly-first Kazakh/Russian UX, curating local scam patterns, and auditing model errors such as the Kazakh `"назар аударыңыз"` false positive) were reviewed, tested, and verified via automated tests (`pytest`, 17/17 passing) and 5-fold cross-validation (`ml/evaluate.py`).
