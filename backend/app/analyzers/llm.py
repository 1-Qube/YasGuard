"""Tier 3: Deep AI multimodal & hard-case reasoner (fast low-latency mode).

Used only for ambiguous messages (when local Tier 0+1 is unsure), screenshots, and voice notes.
- Text sent here is ALWAYS redacted first (see pii.py).
- Strict 12-second HTTP timeout + fast low-latency primary model (~1.6s) + fast backup
  so the UI never hangs for 45 seconds.
- Structured JSON output (`LlmVerdict`) with English, Kazakh, and Russian explanations.
"""
import logging

from pydantic import BaseModel

from app.config import settings
from app.schemas import ScamType, Tactic

log = logging.getLogger("pause.llm")

SYSTEM_PROMPT = """You are Pause., an anti-fraud safety expert protecting ELDERLY people in Kazakhstan.
You analyze messages, screenshots and voice messages in Kazakh, Russian, English, or a mix of Kazakh and Russian.

Common scams in Kazakhstan:
- fake_bank_security: "служба безопасности Kaspi/Halyk", "безопасный счёт", asking for SMS codes, card numbers, or CVV.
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
- explanation_en, explanation_kk, explanation_ru: ONE or TWO very simple, calm sentences for a grandparent,
  explaining what is happening and what to do. Kazakh must be natural Kazakh (Cyrillic).
- extracted_text: for images/audio, the text you read or heard (max 1500 chars); empty for text input.
"""


class LlmVerdict(BaseModel):
    scam_probability: float
    scam_type: ScamType
    tactics: list[Tactic]
    evidence: list[str]
    explanation_en: str
    explanation_kk: str
    explanation_ru: str
    extracted_text: str


_client = None


def _get_client():
    global _client
    if _client is None:
        from google import genai
        from google.genai import types

        # Hard 12-second HTTP timeout so no request can ever stall the elderly UI
        _client = genai.Client(
            api_key=settings.gemini_api_key,
            http_options=types.HttpOptions(timeout=12_000),
        )
    return _client


def _model_attempts() -> list[tuple[str, bool]]:
    """Fast low-latency model order: (model_name, disable_thinking_budget).

    Benchmarked: gemini-3.5-flash-lite (~1.6s) and gemini-3.5-flash with budget=0 (~1.6s)
    are ~20x faster than heavy thinking models while keeping structured JSON accuracy.
    """
    primary = settings.gemini_model
    ordered = [primary, "gemini-3.5-flash-lite", "gemini-3.5-flash"]
    seen: list[tuple[str, bool]] = []
    for name in ordered:
        if not name or any(m == name for m, _ in seen):
            continue
        disable_thinking = (name == "gemini-3.5-flash")
        seen.append((name, disable_thinking))
    return seen


def _call(contents: list) -> LlmVerdict | None:
    if not settings.llm_available:
        return None
    from google.genai import types

    for model_name, disable_thinking in _model_attempts():
        try:
            cfg_kwargs: dict = {
                "system_instruction": SYSTEM_PROMPT,
                "response_mime_type": "application/json",
                "response_schema": LlmVerdict,
                "temperature": 0.1,
            }
            if disable_thinking:
                cfg_kwargs["thinking_config"] = types.ThinkingConfig(thinking_budget=0)
            response = _get_client().models.generate_content(
                model=model_name,
                contents=contents,
                config=types.GenerateContentConfig(**cfg_kwargs),
            )
            result = response.parsed
            if isinstance(result, LlmVerdict):
                result.scam_probability = min(1.0, max(0.0, result.scam_probability))
                return result
            return LlmVerdict.model_validate_json(response.text)
        except Exception as exc:
            log.warning("Deep AI attempt failed (%s); trying fast fallback if available.", type(exc).__name__)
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
        prompt = (
            "This is a screenshot an elderly person received or saw (chat, SMS, website, "
            "payment page). Read all text, check for fake bank/eGov pages, and analyze it."
        )
    else:
        prompt = (
            "This is a voice message or call recording an elderly person received. "
            "Transcribe it (Kazakh/Russian/English) into extracted_text and analyze it. "
            "Also note if the voice sounds robotic or synthetic (possible AI voice clone)."
        )
    return _call([types.Part.from_bytes(data=data, mime_type=mime_type), prompt])
