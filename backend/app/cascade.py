"""The AI CASCADE: the brain of YasGuard.

  Tier 0  rules + link analyzer      (instant, offline)
  Tier 1  our trained ML model       (milliseconds, offline)
  Tier 3  Gemini LLM                 (only when tiers 0-1 are unsure, or for images/voice)

Why a cascade? The free Gemini tier allows only ~10 requests/minute, and every cloud call
is a privacy risk. So cheap local models answer most messages; the LLM handles hard cases.
"""
from functools import lru_cache

from app import explain, pii
from app.analyzers import llm, rules, text_model, url_analyzer
from app.config import settings
from app.schemas import LinkReport, Risk, ScamType, Tactic, Verdict

# Weight of each detector inside the noisy-OR ensemble.
W_ML, W_RULES, W_LINK = 0.85, 0.75, 0.90

# Warning thresholds (shared with ml/evaluate.py).
MEDIUM_THRESHOLD = 0.48
HIGH_THRESHOLD = 0.72


def risk_from_score(score: float) -> Risk:
    if score >= HIGH_THRESHOLD:
        return Risk.high
    if score >= MEDIUM_THRESHOLD:
        return Risk.medium
    return Risk.low


def combine_local_scores(ml: float | None, rule: float, link: float, safety_phrase: bool = False) -> float:
    """Combine rule, link, and ML scores into a single scam probability.

    Note: when ML alone is below 0.50 (meaning ML leans 'legit'), we scale it down softly
    so uncertain legit messages don't cause false alarms for elderly users.
    """
    keep = (1 - W_RULES * rule) * (1 - W_LINK * link)
    if ml is not None:
        eff_ml = ml if ml >= 0.50 else ml * 0.65
        keep *= 1 - W_ML * eff_ml
    score = 1 - keep
    if safety_phrase and link < 0.4 and rule < 0.35:
        # Legitimate bank OTP ("Никому не сообщайте код") or anti-scam PSA.
        score *= 0.35
    return score


def _local(text: str) -> dict:
    """Run tiers 0 and 1 on a piece of text."""
    rule = rules.analyze(text)
    links: list[LinkReport] = [url_analyzer.analyze(u) for u in rule.urls]
    link_score = max((l.score for l in links), default=0.0)
    ml = text_model.predict(text)
    score = combine_local_scores(
        ml.p_scam if ml else None, rule.score, link_score, safety_phrase=rule.safety_phrase
    )

    tactics = list(rule.tactics)
    if link_score >= 0.5 and Tactic.suspicious_link not in tactics:
        tactics.append(Tactic.suspicious_link)
    evidence = list(rule.evidence) + [f"{l.domain}: {l.reasons[0]}" for l in links if l.score >= 0.5]

    scam_type = ScamType.none
    if score >= MEDIUM_THRESHOLD:
        if ml and ml.scam_type != ScamType.none and ml.type_confidence >= 0.3:
            scam_type = ml.scam_type
        else:
            scam_type = rule.type_hint if rule.type_hint != ScamType.none else ScamType.other

    signals = {"rules": rule.score, "link": round(link_score, 4)}
    if ml:
        signals["ml"] = ml.p_scam
    return {
        "score": score, "tactics": tactics, "evidence": evidence, "links": links,
        "scam_type": scam_type, "signals": signals, "tier": 1 if ml else 0,
    }


def _build(local: dict, llm_v: llm.LlmVerdict | None, llm_weight: float,
           extracted: str | None = None, redacted_preview: str | None = None) -> Verdict:
    score = local["score"]
    tactics, evidence, scam_type = local["tactics"], local["evidence"], local["scam_type"]
    signals = dict(local["signals"], ensemble=round(score, 4))
    tier = local["tier"]
    kk = ru = None

    if llm_v is not None:
        tier = 3
        signals["llm"] = round(llm_v.scam_probability, 4)
        score = (1 - llm_weight) * score + llm_weight * llm_v.scam_probability
        tactics = list(dict.fromkeys(tactics + llm_v.tactics))
        evidence = list(dict.fromkeys(evidence + llm_v.evidence))
        if llm_v.scam_type != ScamType.none:
            scam_type = llm_v.scam_type
        kk, ru = llm_v.explanation_kk, llm_v.explanation_ru

    risk = risk_from_score(score)
    if risk == Risk.low:
        scam_type = ScamType.none
    elif scam_type == ScamType.none:
        scam_type = ScamType.other
    # Use Gemini's explanation only if it agrees with the final risk; otherwise use templates.
    if kk is None or (risk == Risk.low) != (llm_v.scam_probability < MEDIUM_THRESHOLD):
        kk, ru = explain.explain(risk, scam_type)

    return Verdict(
        risk=risk, score=round(score, 4), scam_type=scam_type, tactics=tactics,
        evidence=evidence[:8], explanation_kk=kk, explanation_ru=ru,
        action=explain.ACTIONS[risk], links=local["links"], extracted_text=extracted,
        tier_used=tier, signals=signals, redacted_preview=redacted_preview,
    )


@lru_cache(maxsize=512)  # same message twice -> no second Gemini call (saves free quota)
def _llm_text_cached(redacted: str, hints: str):
    return llm.analyze_text(redacted, hints)


def analyze_text(text: str, deep_check: bool = False) -> Verdict:
    local = _local(text)
    redacted = pii.redact(text)
    unsure = settings.safe_below <= local["score"] <= settings.scam_above
    llm_v = None
    if (deep_check or unsure) and settings.llm_available:
        hints = (f"rules_score={local['signals']['rules']}, ml_score={local['signals'].get('ml')}, "
                 f"link_score={local['signals']['link']}, tactics={[t.value for t in local['tactics']]}")
        llm_v = _llm_text_cached(redacted, hints)
    return _build(local, llm_v, llm_weight=0.5, redacted_preview=redacted)


def analyze_url(url: str) -> Verdict:
    report = url_analyzer.analyze(url)
    local = {
        "score": report.score,
        "tactics": [Tactic.suspicious_link] if report.score >= 0.5 else [],
        "evidence": report.reasons if report.score >= MEDIUM_THRESHOLD else [],
        "links": [report],
        "scam_type": ScamType.other if report.score >= MEDIUM_THRESHOLD else ScamType.none,
        "signals": {"link": report.score},
        "tier": 0,
    }
    v = _build(local, None, 0)
    if v.risk != Risk.low:
        v.explanation_kk = "Бұл сілтеме жалған болуы мүмкін. Ашпаңыз және карта деректерін енгізбеңіз."
        v.explanation_ru = "Эта ссылка может быть поддельной. Не открывайте её и не вводите данные карты."
    return v


class LlmUnavailable(Exception):
    pass


def analyze_media(data: bytes, mime_type: str, kind: str) -> Verdict:
    """Screenshot or voice: Gemini reads/hears it, then our local tiers double-check the text."""
    if not settings.llm_available:
        raise LlmUnavailable("Gemini API key is not set")
    llm_v = llm.analyze_media(data, mime_type, kind)
    if llm_v is None:
        raise LlmUnavailable("Gemini did not respond (quota or network)")
    extracted = llm_v.extracted_text.strip()
    local = _local(extracted) if extracted else {
        "score": 0.0, "tactics": [], "evidence": [], "links": [], "scam_type": ScamType.none,
        "signals": {"rules": 0.0, "link": 0.0}, "tier": 0,
    }
    # Gemini saw the full picture/voice (visual and tone cues), so it gets more weight here.
    return _build(local, llm_v, llm_weight=0.6, extracted=extracted or None)
