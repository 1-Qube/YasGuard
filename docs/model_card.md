# Pause. — Model Cards

## Model 1: `kazscam-tfidf-logreg` (Multilingual Scam Text Classifier)

- **Task:** Binary scam detection (`scam` vs `legit`) + 12-class Kazakhstani scam-type classification.
- **Languages:** Russian (`ru`), Kazakh Cyrillic (`kk`), and Kazakh–Russian code-switching (`mix`).
- **Architecture:**
  - Feature extraction: `FeatureUnion` of character n-grams (`char_wb`, 2–5 chars, sublinear TF-IDF) + word n-grams (1–2 words, sublinear TF-IDF).
  - Classifier: L2-regularized Logistic Regression (`C=10`, balanced class weights).
  - Combined in `cascade.py` via noisy-OR ensemble with Tier 0 tactic rules and the Kazakh brand URL analyzer.
- **Why character n-grams?** Kazakh is agglutinative (many suffixes on the same root) and code-switching mixes Kazakh suffixes onto Russian stems (e.g., `"Kaspi-дан"`, `"безопасный счёт-қа"`). Character n-grams capture these naturally at ~1.2 ms/message on CPU.
- **5-Fold Cross-Validation Results (478 training messages):**
  - Precision: **0.97** · Recall: **0.99** · F1: **0.98** · False-alarm rate: **0.03**
  - By language: `kk` F1 = **0.98**, `mix` F1 = **1.00**, `ru` F1 = **0.97**
  - 12-class scam-type classification accuracy: **0.81**
  - Local resolution rate (skipping cloud LLM): **86%** (1.3 ms/message on CPU)
- **Strict Unseen Hold-Out Test Set (`holdout_test.csv`, 80 messages never used in training):**
  - Precision: **1.00** · Recall: **1.00** · F1: **1.00** · False-alarm rate: **0.00** · 12-class accuracy: **1.00**
- **Known Limitations:**
  - Both the 478-message corpus and the 80-message hold-out set are author-curated from public Kazakhstan scam patterns rather than wild real-world SMS logs; real-world accuracy on brand-new slang will be lower until expanded via the PII-redacted `/v1/feedback` loop.
  - Short casual family messages asking to transfer money (e.g., *"Мама, Kaspi-ге 5 000 переведи, обедке"*) can score ~0.49 locally and are routed to Tier 3 (Gemini) for context check.
  - Linguistic edge case found and fixed during error analysis: Kazakh `"Назар аударыңыз!"` (*"Pay attention!"*) shares the verb `"аударыңыз"` with *"transfer money"* — fixed via negative lookbehind in `rules.py`.

---

## Model 2: `context-fusion-logreg` (On-Device Call + Banking Behavior Scorer)

- **Task:** Predict whether an active or just-ended phone/VoIP call is a coerced-transfer scam — **using zero call audio**.
- **Inputs (13 features):**
  - Core signals: `unknown_caller`, `foreign_or_voip`, `reported_number`, `long_call` (`duration / 300s`), `bank_app_opened_during_call`, `bank_app_opened_after_call`, `otp_sms_arrived_during_call`, `remote_access_app_opened`, `remote_access_app_installed`, `repeated_unknown_calls`.
  - Interaction terms: `unknown × bank_during`, `unknown × otp`, `unknown × remote_access` (these ensure that calling a *saved* family member while opening Kaspi stays **low risk**!).
- **Deployment:** Trained in Python (`backend/ml/train_fusion.py`), exported to `android/app/src/main/assets/fusion_weights.json`, and executed natively in Kotlin (`ContextFusionEngine.kt`) in < 1 ms completely offline.
- **5-Fold Cross-Validation Results (1,200 simulated sessions):**
  - Precision: **0.99** · Recall: **0.99** · F1: **0.99** · False-alarm rate: **0.01**
- **Known Limitations:**
  - Trained on a simulated behavioral benchmark because collecting real elderly call+bank telemetry raises privacy concerns.
  - Requires Android `PACKAGE_USAGE_STATS` and `NotificationListenerService` permissions to operate automatically; without them, manual checking and the demo simulator still function.
