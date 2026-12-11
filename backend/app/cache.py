"""Privacy-safe two-layer verdict cache for Pause.

Saves external Deep AI API quota and cuts response time to < 2 ms for:
  1. Exact normalized matches (after PII redaction + lowercasing + punctuation stripping),
     so different card numbers / phone numbers / 4-digit SMS codes hit the SAME cache entry.
  2. Common Kazakhstani scam archetypes (e.g. "I am from Kaspi and need your SMS code",
     fake safe-account transfer, AnyDesk remote access, card CVV theft) resolved locally
     from canonical fingerprints with zero external API calls.

Raw user text is NEVER persisted — only SHA-256 hashes and serialized Verdict JSON.
"""
import hashlib
import json
import re
import time
from collections import OrderedDict
from threading import Lock

from app import db, pii
from app.schemas import Risk, ScamType, Tactic, Verdict

MAX_MEM_ITEMS = 2048
TTL_SECONDS = 24 * 3600

_lock = Lock()
_mem: OrderedDict[str, tuple[float, Verdict]] = OrderedDict()
_stats = {"hits": 0, "misses": 0, "archetype_hits": 0, "api_calls_saved": 0}

_PUNCT_RE = re.compile(r"[^\w\s\[\]]+", re.UNICODE)
_SPACE_RE = re.compile(r"\s+")
_BANK_OR_AUTH_RE = re.compile(
    r"\b(kaspi|каспи|halyk|халык|халық|forte|форте|jusan|жусан|bereke|egov|егов|bank|банк|нацбанк|полици|police|кнб|ұқк)\b",
    re.IGNORECASE,
)


def normalize_for_cache(text: str) -> str:
    """Redact PII, normalize numbers/spacing/punctuation so minor variations share one key."""
    redacted = pii.redact(text).lower()
    cleaned = _PUNCT_RE.sub(" ", redacted)
    cleaned = re.sub(r"\b\d+\b", "[num]", cleaned)
    return _SPACE_RE.sub(" ", cleaned).strip()


def exact_key(text: str, deep_check: bool = False) -> str:
    norm = normalize_for_cache(text)
    digest = hashlib.sha256(norm.encode("utf-8")).hexdigest()[:32]
    prefix = "deep" if deep_check else "norm"
    return f"{prefix}:{digest}"


def archetype_key(text: str, tactics: list[Tactic], scam_type: ScamType, safety_phrase: bool) -> str | None:
    """Return a canonical cache key for ultra-common KZ scam templates so variations hit cache."""
    if safety_phrase:
        return None
    tset = set(tactics)
    has_brand = bool(_BANK_OR_AUTH_RE.search(text))

    if Tactic.remote_access in tset:
        return "arch:remote_access"
    if Tactic.otp_request in tset and (has_brand or Tactic.authority in tset or Tactic.urgency in tset):
        return "arch:bank_otp_request"
    if Tactic.otp_request in tset and re.search(r"\b(cvv|cvc)\b|артындағы үш сан|тр[еёи]х? цифр", text, re.IGNORECASE):
        return "arch:card_cvv_request"
    if Tactic.personal_data_request in tset and (has_brand or re.search(r"\b(cvv|cvc|pin|пин)\b", text, re.IGNORECASE)):
        return "arch:card_details_request"
    if Tactic.payment_request in tset and (Tactic.authority in tset or Tactic.secrecy in tset or has_brand):
        return "arch:coerced_bank_transfer"
    if Tactic.emotional_pressure in tset and (Tactic.payment_request in tset or Tactic.urgency in tset or Tactic.secrecy in tset):
        return "arch:relative_in_trouble"
    if scam_type in {ScamType.fake_bank_security, ScamType.fake_authority, ScamType.remote_access} and len(tset) >= 2:
        return f"arch:{scam_type.value}:{'+'.join(sorted(t.value for t in tset))}"
    return None


def _clone_as_cached(v: Verdict, kind: str = "exact") -> Verdict:
    copy = v.model_copy(deep=True)
    copy.signals = dict(copy.signals)
    copy.signals["cache_hit"] = 1.0
    if kind == "archetype":
        copy.signals["archetype_cache"] = 1.0
    return copy


def get(key: str, *, saved_api: bool = False, kind: str = "exact") -> Verdict | None:
    now = time.time()
    with _lock:
        item = _mem.get(key)
        if item is not None:
            ts, verdict = item
            if now - ts <= TTL_SECONDS:
                _mem.move_to_end(key)
                _stats["hits"] += 1
                if kind == "archetype":
                    _stats["archetype_hits"] += 1
                if saved_api:
                    _stats["api_calls_saved"] += 1
                return _clone_as_cached(verdict, kind=kind)
            del _mem[key]

    # Fallback to persistent SQLite cache across restarts
    row = db.get_cached_verdict(key, max_age_seconds=TTL_SECONDS)
    if row is not None:
        try:
            verdict = Verdict.model_validate_json(row["verdict_json"])
            with _lock:
                _mem[key] = (now, verdict)
                if len(_mem) > MAX_MEM_ITEMS:
                    _mem.popitem(last=False)
                _stats["hits"] += 1
                if kind == "archetype":
                    _stats["archetype_hits"] += 1
                if saved_api:
                    _stats["api_calls_saved"] += 1
            return _clone_as_cached(verdict, kind=kind)
        except Exception:
            return None

    with _lock:
        _stats["misses"] += 1
    return None


def put(key: str, verdict: Verdict) -> None:
    now = time.time()
    clean = verdict.model_copy(deep=True)
    clean.signals = {k: val for k, val in clean.signals.items() if k not in {"cache_hit", "archetype_cache"}}
    clean.redacted_preview = None  # Never cache per-request preview snippet inside shared cache
    with _lock:
        _mem[key] = (now, clean)
        _mem.move_to_end(key)
        if len(_mem) > MAX_MEM_ITEMS:
            _mem.popitem(last=False)
    db.put_cached_verdict(key, clean.model_dump_json())


def clear() -> None:
    with _lock:
        _mem.clear()
        for k in _stats:
            _stats[k] = 0


def stats() -> dict:
    with _lock:
        mem_size = len(_mem)
        s = dict(_stats)
    total = s["hits"] + s["misses"]
    return {
        "mem_entries": mem_size,
        "db_entries": db.count_cached_verdicts(),
        "hits": s["hits"],
        "misses": s["misses"],
        "archetype_hits": s["archetype_hits"],
        "api_calls_saved": s["api_calls_saved"],
        "hit_rate_pct": round((s["hits"] / total) * 100, 1) if total else 0.0,
    }
