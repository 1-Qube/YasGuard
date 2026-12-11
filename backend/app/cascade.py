"""The AI CASCADE: the brain of Pause.

  Tier 0  rules + link analyzer      (instant, offline)
  Tier 1  our trained ML model       (milliseconds, offline)
  Tier 3  Gemini LLM                 (only when tiers 0-1 are unsure, or for images/voice)

Why a cascade? The free Gemini tier allows only ~10-15 requests/minute, and every cloud call
is a privacy risk. So cheap local models answer most messages; the LLM handles hard cases.
"""
from functools import lru_cache
import time

from app import cache, explain, pii
from app.analyzers import llm, rules, text_model, url_analyzer
from app.config import settings
from app.schemas import LinkReport, LiveCallCoaching, Risk, ScamType, Tactic, Verdict

W_ML, W_RULES, W_LINK = 0.85, 0.75, 0.90

MEDIUM_THRESHOLD = 0.48
HIGH_THRESHOLD = 0.72


def risk_from_score(score: float) -> Risk:
    if score >= HIGH_THRESHOLD:
        return Risk.high
    if score >= MEDIUM_THRESHOLD:
        return Risk.medium
    return Risk.low


def combine_local_scores(ml: float | None, rule: float, link: float, safety_phrase: bool = False) -> float:
    keep = (1 - W_RULES * rule) * (1 - W_LINK * link)
    if ml is not None:
        eff_ml = ml if ml >= 0.50 else ml * 0.65
        keep *= 1 - W_ML * eff_ml
    score = 1 - keep
    if not safety_phrase and rule >= 0.70:
        score = max(score, rule)
    if safety_phrase and link < 0.4 and rule < 0.35:
        score *= 0.35
    return score


def _local(text: str) -> dict:
    rule = rules.analyze(text)
    links: list[LinkReport] = [url_analyzer.analyze(u, live=False) for u in rule.urls]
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
        "safety_phrase": rule.safety_phrase,
    }


def _build(
    local: dict,
    llm_v: llm.LlmVerdict | None,
    llm_weight: float,
    extracted: str | None = None,
    redacted_preview: str | None = None,
) -> Verdict:
    score = local["score"]
    tactics, evidence, scam_type = local["tactics"], local["evidence"], local["scam_type"]
    signals = dict(local["signals"], ensemble=round(score, 4))
    tier = local["tier"]
    en = kk = ru = None

    if llm_v is not None:
        tier = 3
        signals["llm"] = round(llm_v.scam_probability, 4)
        score = (1 - llm_weight) * score + llm_weight * llm_v.scam_probability
        tactics = list(dict.fromkeys(tactics + llm_v.tactics))
        evidence = list(dict.fromkeys(evidence + llm_v.evidence))
        if llm_v.scam_type != ScamType.none:
            scam_type = llm_v.scam_type
        en, kk, ru = llm_v.explanation_en, llm_v.explanation_kk, llm_v.explanation_ru

    risk = risk_from_score(score)
    if risk == Risk.low:
        scam_type = ScamType.none
    elif scam_type == ScamType.none:
        scam_type = ScamType.other

    # Use Gemini's explanation only if it agrees with the final risk; otherwise use templates.
    if kk is None or (risk == Risk.low) != (llm_v.scam_probability < MEDIUM_THRESHOLD):
        en, kk, ru = explain.explain(risk, scam_type)

    return Verdict(
        risk=risk, score=round(score, 4), scam_type=scam_type, tactics=tactics,
        evidence=evidence[:8], explanation_en=en or "", explanation_kk=kk, explanation_ru=ru,
        action=explain.ACTIONS[risk], links=local["links"], extracted_text=extracted,
        tier_used=tier, signals=signals, redacted_preview=redacted_preview,
    )


@lru_cache(maxsize=512)
def _llm_text_cached(redacted: str, hints: str):
    return llm.analyze_text(redacted, hints)


def analyze_text(text: str, deep_check: bool = False) -> Verdict:
    redacted = pii.redact(text)
    ekey = cache.exact_key(text, deep_check=deep_check)

    # 1. Instant exact normalized cache lookup (different card/OTP numbers hit the same key!)
    cached = cache.get(ekey, saved_api=deep_check, kind="exact")
    if cached is not None:
        cached.redacted_preview = redacted
        return cached

    local = _local(text)

    # 2. Common KZ scam archetype cache (e.g. "I am from Kaspi, say me a code") -> zero external API!
    akey = cache.archetype_key(text, local["tactics"], local["scam_type"], local.get("safety_phrase", False))
    if not deep_check and akey is not None and local["score"] >= HIGH_THRESHOLD:
        arch_cached = cache.get(akey, saved_api=True, kind="archetype")
        if arch_cached is not None:
            if local["evidence"]:
                arch_cached.evidence = list(dict.fromkeys(local["evidence"] + arch_cached.evidence))[:8]
            arch_cached.redacted_preview = redacted
            cache.put(ekey, arch_cached)
            return arch_cached
        verdict = _build(local, None, llm_weight=0.0, redacted_preview=redacted)
        cache.put(akey, verdict)
        cache.put(ekey, verdict)
        return verdict

    unsure = settings.safe_below <= local["score"] <= settings.scam_above
    llm_v = None
    if (deep_check or unsure) and settings.llm_available:
        hints = (
            f"rules_score={local['signals']['rules']}, ml_score={local['signals'].get('ml')}, "
            f"link_score={local['signals']['link']}, tactics={[t.value for t in local['tactics']]}"
        )
        llm_v = _llm_text_cached(redacted, hints)

    verdict = _build(local, llm_v, llm_weight=0.5, redacted_preview=redacted)
    cache.put(ekey, verdict)
    if akey is not None and verdict.risk == Risk.high:
        cache.put(akey, verdict)
    return verdict


def analyze_live_call(
    transcript: str,
    lang: str = "en",
    call_duration_sec: int = 0,
    unknown_caller: bool = True,
) -> LiveCallCoaching:
    """Ultra-fast (< 5 ms) local + cached analysis for live speakerphone call coaching."""
    t0 = time.perf_counter()
    ekey = cache.exact_key(transcript, deep_check=False)
    cached = cache.get(ekey, saved_api=False, kind="exact")
    cache_hit = cached is not None

    if cached is not None:
        score = cached.score
        scam_type = cached.scam_type
        tactics = list(cached.tactics)
        evidence = list(cached.evidence)
    else:
        local = _local(transcript)
        score = local["score"]
        scam_type = local["scam_type"]
        tactics = list(local["tactics"])
        evidence = list(local["evidence"])
        # Check/seed archetype cache so common scam call scripts stay instant
        akey = cache.archetype_key(transcript, tactics, scam_type, local.get("safety_phrase", False))
        if akey is not None and score >= HIGH_THRESHOLD:
            arch_v = cache.get(akey, saved_api=True, kind="archetype")
            if arch_v is not None:
                cache_hit = True
            else:
                v = _build(local, None, 0.0, redacted_preview=pii.redact(transcript))
                cache.put(akey, v)
                cache.put(ekey, v)
        else:
            v = _build(local, None, 0.0, redacted_preview=pii.redact(transcript))
            cache.put(ekey, v)

    # Mild contextual boost when an unknown caller uses manipulative tactics on a live call
    if unknown_caller and tactics and score >= 0.35:
        score = min(0.99, score + (0.06 if call_duration_sec >= 60 else 0.04))

    risk = risk_from_score(score)
    if risk == Risk.low:
        scam_type = ScamType.none
    elif scam_type == ScamType.none:
        scam_type = ScamType.other

    coach = explain.live_call_coaching(risk, scam_type, tactics)
    latency_ms = round((time.perf_counter() - t0) * 1000, 2)
    return LiveCallCoaching(
        risk=risk,
        score=round(score, 4),
        scam_type=scam_type,
        tactics=tactics,
        evidence=evidence[:6],
        should_trigger_stop=(risk == Risk.high),
        cache_hit=cache_hit,
        latency_ms=latency_ms,
        **coach,
    )


def analyze_url(url: str) -> Verdict:
    report = url_analyzer.analyze(url, live=settings.live_url_checks)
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
        v.explanation_en = "This link looks suspicious or fake. Do not open it or enter any card details."
        v.explanation_kk = "Бұл сілтеме жалған болуы мүмкін. Ашпаңыз және карта деректерін енгізбеңіз."
        v.explanation_ru = "Эта ссылка может быть поддельной. Не открывайте её и не вводите данные карты."
    elif report.official:
        v.explanation_en = f"{report.domain} is a verified official domain."
        v.explanation_kk = f"{report.domain} — ресми тексерілген сайт."
        v.explanation_ru = f"{report.domain} — официальный проверенный сайт."
    return v


class LlmUnavailable(Exception):
    pass


def analyze_media(data: bytes, mime_type: str, kind: str) -> Verdict:
    if not settings.llm_available:
        raise LlmUnavailable("Deep AI is not configured")
    llm_v = llm.analyze_media(data, mime_type, kind)
    if llm_v is None:
        raise LlmUnavailable("Deep AI did not respond (quota or network)")
    extracted = llm_v.extracted_text.strip()
    local = _local(extracted) if extracted else {
        "score": 0.0, "tactics": [], "evidence": [], "links": [], "scam_type": ScamType.none,
        "signals": {"rules": 0.0, "link": 0.0}, "tier": 0,
    }
    return _build(local, llm_v, llm_weight=0.6, extracted=extracted or None)
