"""Tier 3: Gemini LLM reasoner (free tier).

Used only for hard cases (the cheap tiers are unsure), for screenshots, and for voice messages.
- Text sent here is ALWAYS redacted first (see pii.py).
- Gemini must answer in a strict JSON schema, so the result is machine-checkable.
- The LLM is never the only judge: cascade.py blends its score with our own rules + ML model.
"""
import logging

from pydantic import BaseModel

from app.config import settings
from app.schemas import ScamType, Tactic

log = logging.getLogger("yasguard.llm")

SYSTEM_PROMPT = """You are YasGuard, an anti-fraud expert protecting ELDERLY people in Kazakhstan.
You analyze messages, screenshots and voice messages in Kazakh, Russian, or a mix of both.

Common scams in Kazakhstan:
- fake_bank_security: "служба безопасности Kaspi/Halyk", "безопасный счёт", asking for SMS codes or card data.
- fake_authority: fake police, KNB/ҰҚК, AFM, prosecutor, National Bank; "тайна следствия", "you are a witness".
- relative_in_trouble: "мама, я попал в ДТП", new number, urgent money; may use AI voice clones.
- social_payment: fake pension/ENPF/eGov payouts or compensations that ask for card data or a fee.
- operator_sim: "your SIM/number will be blocked, tell the code" (Kcell, Beeline, Tele2).
- marketplace_delivery: fake OLX/Krisha "safe deal", fake Kazpost delivery payment links.
- account_takeover: "vote for my niece", "send me the code I sent by mistake", fake WhatsApp/Telegram support.
- investment: guaranteed high returns, crypto, "approved by the President", fake KazMunayGas shares.
- remote_access: install AnyDesk/RustDesk/TeamViewer or share screen.
- prize_lottery: you won a car/prize, pay tax/fee first.
- job_dropper: easy money for using/renting your bank card.

Legitimate messages also exist: real bank OTP messages that say "never tell this code to anyone",
purchase/transfer notifications, family chats, clinic reminders, official warnings ABOUT scams.
Do not flag those as scams. Personal data in the input is masked like [CARD], [PHONE], [CODE].

Rules:
- scam_probability: 0.0 (surely safe) .. 1.0 (surely scam). Be calibrated, do not exaggerate.
- evidence: short exact quotes or visual signs from the input.
- explanation_kk and explanation_ru: ONE or TWO very simple sentences for a grandmother,
  saying what is happening and what to do. Kazakh must be natural Kazakh (Cyrillic).
- extracted_text: for images/audio, the text you read or heard (max 1500 chars); empty for text input.
"""


class LlmVerdict(BaseModel):
    scam_probability: float
    scam_type: ScamType
    tactics: list[Tactic]
    evidence: list[str]
    explanation_kk: str
    explanation_ru: str
    extracted_text: str


_client = None


def _get_client():
    global _client
    if _client is None:
        from google import genai  # imported lazily so the app starts even without the package

        _client = genai.Client(api_key=settings.gemini_api_key)
    return _client


def _call(contents: list) -> LlmVerdict | None:
    if not settings.llm_available:
        return None
    from google.genai import types

    try:
        response = _get_client().models.generate_content(
            model=settings.gemini_model,
            contents=contents,
            config=types.GenerateContentConfig(
                system_instruction=SYSTEM_PROMPT,
                response_mime_type="application/json",
                response_schema=LlmVerdict,
                temperature=0.1,
            ),
        )
        result = response.parsed
        if isinstance(result, LlmVerdict):
            result.scam_probability = min(1.0, max(0.0, result.scam_probability))
            return result
        return LlmVerdict.model_validate_json(response.text)
    except Exception as exc:  # quota exceeded, network down, bad key... -> fall back gracefully
        log.warning("Gemini call failed: %s", exc)
        return None


def analyze_text(redacted_text: str, hints: str) -> LlmVerdict | None:
    prompt = (
        f"Analyze this message received by an elderly person.\n"
        f"Signals from our local detectors: {hints}\n\nMESSAGE:\n<<<\n{redacted_text}\n>>>"
    )
    return _call([prompt])


def analyze_media(data: bytes, mime_type: str, kind: str) -> LlmVerdict | None:
    from google.genai import types

    if kind == "image":
        prompt = ("This is a screenshot an elderly person received or saw (chat, SMS, website, "
                  "payment page). Read all text, check for fake bank/eGov pages, and analyze it.")
    else:
        prompt = ("This is a voice message or call recording an elderly person received. "
                  "Transcribe it (Kazakh/Russian) into extracted_text and analyze it. "
                  "Also note if the voice sounds robotic or synthetic (possible AI voice clone).")
    return _call([types.Part.from_bytes(data=data, mime_type=mime_type), prompt])
