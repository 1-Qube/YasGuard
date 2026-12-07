# Pause. — Setup Guide & Infomatrix Asia 3-Minute Defense Script

*(Brand: **Pause.** — "Take a breath. Check before you act." · Repository: `YasGuard`)*

## Part 1: Running YasGuard Right Now (5 minutes on your PC)

### 1. Add your free Gemini API key (optional — offline Tier 0+1 works without it!)
1. Go to https://aistudio.google.com/apikey and create a free API key.
2. Copy `backend\.env.example` to `backend\.env`.
3. Paste your key after `GEMINI_API_KEY=` and save. **Never share `.env` or push it to GitHub.**

### 2. Start the AI backend + Web Demo Simulator
Open PowerShell in `C:\Users\Nomad\YasGuard\backend`:
```powershell
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```
Open your browser at **http://localhost:8000/**!
- Test messages in Russian, Kazakh, and mixed speech.
- Test fake Kaspi/eGov links.
- Upload a WhatsApp screenshot or a voice note (requires Gemini key in `.env`).
- Open the **Call + Bank Simulator** tab to test Context Fusion live!

### 3. Build & Install the Android App on Your Phone
1. Install **Android Studio** (https://developer.android.com/studio) with default SDK settings.
2. Open the folder `C:\Users\Nomad\YasGuard\android` in Android Studio and wait for Gradle sync (~2–5 min).
3. Plug in an Android 10+ phone via USB (enable *Developer options → USB debugging*).
4. Click **Run (▶)** in Android Studio to install YasGuard on the phone.
5. Connect the phone to your laptop's AI backend over USB (works even with **no Wi-Fi** at the competition booth!):
   ```powershell
   adb reverse tcp:8000 tcp:8000
   ```
   (If `adb` is not on PATH, run `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse tcp:8000 tcp:8000`.)
6. Inside the YasGuard Android app → **🛡️ Защита (Guard)** tab:
   - Enter a family phone number (e.g. your own second phone or parent's number).
   - Tap **Test AI Server Connection** → should say `✅ AI сервер отвечает!`.
   - Tap **🚨 Simulate Scam Call STOP Alert** to test the red full-screen voice warning!
   - Enable permissions 1–4 for live WhatsApp/SMS/Kaspi protection.

---

## Part 2: 3-Minute Infomatrix Asia Pitch (English)

> Remember: Infomatrix Asia presentations and Q&A must be in **English**.

### 0:00 – 0:35 | The Problem (Kazakhstan context)
"In Kazakhstan, authorities blocked around **85 million fraudulent calls**, yet losses still reach tens of billions of tenge every year — and elderly citizens are the hardest hit. When telecom operators tightened GSM filtering, scammers migrated to **WhatsApp and Telegram**, using Kazakh, Russian, and mixed code-switching speech, fake Kaspi and eGov links, and AI voice clones. Existing tools like Truecaller only check known phone numbers, and Google's Pixel Scam Detection doesn't support Kazakh or Russian and requires a Pixel phone."

### 0:35 – 1:15 | Our Key Innovation: Context Fusion (Honest Engineering)
"When I started designing YasGuard, I hit a real Android security wall: **Android blocks third-party apps from listening to live phone-call audio** — any normal app receives silence during a call. Instead of faking it or breaking privacy, I designed **Context Fusion**: an on-device Machine Learning model that watches *behavior*, not voice. When an unknown caller or WhatsApp call is active, and the elderly user opens **Kaspi, Halyk, or AnyDesk**, or an **SMS OTP code arrives**, our on-device Logistic Regression model runs in under 1 millisecond and triggers a full-screen red **STOP** screen, reads the warning aloud in Kazakh or Russian, and offers one tap to call their son or daughter. Crucially, if their *saved* son calls and they open Kaspi to send lunch money, our interaction features recognize it as **safe**."

### 1:15 – 2:05 | 3-Tier AI Cascade & KazScam Dataset
"For messages, links, screenshots, and voice notes, YasGuard uses a **3-tier AI cascade**:
- **Tier 0** runs offline manipulation-tactic rules and a Kazakh brand look-alike URL detector (`kaspi-verify.online`, `ka5pi.kz`).
- **Tier 1** is our own multilingual character+word n-gram ML classifier trained on **KazScam**, a curated dataset of 274 Kazakhstani scam and legitimate messages in Kazakh, Russian, and code-switched text.
- **Tier 3** calls Gemini multimodal only when Tier 0–1 is uncertain (23% of text messages) or for screenshots and voice recordings — and only **after** our PII redactor masks card numbers, IINs, phone numbers, and SMS codes.
In 5-fold cross-validation, our local ensemble reaches **0.98 F1** across Kazakh, Russian, and mixed text at **1.2 ms** per message, cutting cloud API usage by **77%**."

### 2:05 – 2:50 | Live Demo
1. Show the elderly home screen (huge buttons, Kazakh/Russian toggle, voice readout).
2. Paste or share a mixed Kazakh–Russian scam message → show red verdict + AI Transparency Panel + PII redaction.
3. Show a real Kaspi OTP message (`"Никому не сообщайте этот код"`) → show **green SAFE** (no false alarm!).
4. Tap **Simulate Scam Call STOP Alert** → phone flashes red STOP and speaks the warning aloud with one tap to call family.

### 2:50 – 3:00 | Responsible AI & Close
"YasGuard runs local-first, never records call audio, masks personal data, explains every decision in plain Kazakh and Russian, and keeps family in the loop. Thank you — I'd be happy to answer your questions."

---

## Part 3: Tough Judge Questions & Short Answers

1. **"Wait — can your app really listen to phone calls?"**
   *Answer:* "No, and that's intentional. Android blocks third-party apps from reading live call audio for privacy. That's why we built two legal, privacy-safe mechanisms: **Context Fusion** during live calls (detecting unknown call + banking app + OTP with zero audio) and **audio upload/share** for WhatsApp voice notes or call recordings."
2. **"Why didn't you just send everything to ChatGPT or Gemini?"**
   *Answer:* "Three reasons: privacy (we don't want to send every private family SMS to the cloud), latency & offline reliability (Tier 0–1 works in 1.2 ms even without internet), and cost (77% of messages never need an LLM call)."
3. **"Isn't 274 samples small for an ML dataset?"**
   *Answer:* "Yes — it's an honest seed dataset covering 12 Kazakhstani scam categories and hard negatives across Kazakh, Russian, and code-switching. We used strict 5-fold cross-validation so the model is never tested on training data, and we built a PII-redacted `/v1/feedback` loop so the dataset grows safely from real user corrections."
4. **"What happens if an elderly person calls their real daughter and sends her money on Kaspi?"**
   *Answer:* "Great question! Our Context Fusion model includes interaction features (`unknown_caller × bank_app`) and was trained with family-transfer negative examples. Because the daughter is in Contacts (`unknown_caller = 0`), the score stays under 1% — no false alarm."
5. **"What was the hardest bug you discovered?"**
   *Answer:* "During error analysis, an official Kazakh police warning — *'Назар аударыңыз! Kaspi ешқашан SMS кодты сұрамайды'* — was flagged as a scam! In Kazakh, *'аударыңыз'* means both *'transfer money'* and *'pay attention'* (in *'назар аударыңыз'*). Fixing that context bug dropped our Kazakh false-alarm rate to 0%."
6. **"How much of this did you write vs. AI?"**
   *Answer:* "I disclosed everything in `docs/ai_disclosure.md`. I used AI coding tools to help write boilerplate Kotlin and FastAPI code, while I drove the problem research, the Kazakhstan-specific scam taxonomy, the Context Fusion architecture pivot, error analysis, and testing — and I can walk you through every file and equation."
