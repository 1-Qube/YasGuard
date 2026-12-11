"""Pause. API (v1.0) — production-ready FastAPI backend.

Start locally:  uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
Live Web App:   http://localhost:8000/
Swagger docs:   http://localhost:8000/docs
"""
import logging
import time
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, File, HTTPException, Request, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse

from app import cache, cascade, db, pii, security
from app.analyzers import context_fusion, phone_analyzer, text_model
from app.config import MODEL_PATH, settings
from app.schemas import (
    ContextEvent,
    FeedbackRequest,
    LiveCallCoaching,
    LiveCallRequest,
    PhoneReportRequest,
    PhoneRequest,
    TextRequest,
    UrlRequest,
    Verdict,
)

logging.basicConfig(level=logging.INFO)
log = logging.getLogger("pause.api")

STATIC_INDEX = Path(__file__).resolve().parent / "static" / "index.html"
MAX_UPLOAD = 15 * 1024 * 1024  # 15 MB
IMAGE_TYPES = {"image/png", "image/jpeg", "image/webp", "image/heic"}
AUDIO_TYPES = {
    "audio/ogg", "audio/mpeg", "audio/mp4", "audio/aac", "audio/wav", "audio/x-wav",
    "audio/webm", "audio/amr", "audio/3gpp", "audio/opus", "audio/m4a", "audio/x-m4a",
}


def ensure_models_ready() -> None:
    """Auto-train ML models on a fresh container/deploy if model artifacts are absent."""
    if not MODEL_PATH.exists():
        log.info("Text ML model missing — auto-training KazScam classifier…")
        from ml.train import main as train_text

        train_text()
        text_model._load.cache_clear()
    if not context_fusion.FUSION_WEIGHTS_PATH.exists():
        log.info("Context Fusion weights missing — auto-training behavioral model…")
        from ml.train_fusion import train_and_evaluate

        train_and_evaluate()
        context_fusion.load_weights.cache_clear()


@asynccontextmanager
async def lifespan(_app: FastAPI):
    db.init_db()
    ensure_models_ready()
    yield


app = FastAPI(
    title="Pause. API",
    version="1.0.0",
    description="Pause. — AI scam safety for elderly people in Kazakhstan (Kazakh / Russian / English).",
    lifespan=lifespan,
)
app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.cors_origins,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.get("/", include_in_schema=False)
def root():
    if STATIC_INDEX.exists():
        return FileResponse(STATIC_INDEX, headers={"Cache-Control": "no-cache"})
    return {"service": "Pause. API", "docs": "/docs"}


@app.get("/health")
def health() -> dict:
    return {
        "status": "ok",
        "service": "Pause.",
        "version": "1.0.0",
        "ml_model_loaded": text_model.is_loaded(),
        "ml_model": text_model.info(),
        "fusion_model": context_fusion.load_weights().get("meta", {}),
        "llm_available": settings.llm_available,
        "live_url_checks": settings.live_url_checks,
        "cache": cache.stats(),
    }


@app.get("/v1/stats")
def stats(request: Request) -> dict:
    """Anonymized aggregate stats (cascade efficiency, latency, counts — zero user text stored)."""
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    db.init_db()
    out = db.get_stats()
    out["cache"] = cache.stats()
    return out


@app.post("/v1/analyze/text", response_model=Verdict)
def analyze_text(req: TextRequest, request: Request) -> Verdict:
    security.check_auth_and_rate_limit(request, ai_heavy=req.deep_check)
    t0 = time.perf_counter()
    v = cascade.analyze_text(req.text, deep_check=req.deep_check)
    db.log_analysis("text", v.risk.value, v.tier_used, v.scam_type.value, (time.perf_counter() - t0) * 1000)
    return v


@app.post("/v1/analyze/url", response_model=Verdict)
def analyze_url(req: UrlRequest, request: Request) -> Verdict:
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    t0 = time.perf_counter()
    v = cascade.analyze_url(req.url)
    db.log_analysis("url", v.risk.value, v.tier_used, v.scam_type.value, (time.perf_counter() - t0) * 1000)
    return v


@app.post("/v1/analyze/phone", response_model=Verdict)
def analyze_phone(req: PhoneRequest, request: Request) -> Verdict:
    """Check a phone number or KZ shortcode against official numbers, foreign prefixes & community reports."""
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    db.init_db()
    t0 = time.perf_counter()
    v = phone_analyzer.analyze(req.phone)
    db.log_analysis("phone", v.risk.value, v.tier_used, v.scam_type.value, (time.perf_counter() - t0) * 1000)
    return v


@app.post("/v1/report/phone")
def report_phone(req: PhoneReportRequest, request: Request) -> dict:
    """Community scam reporting: stores a normalized phone number in SQLite threat intel."""
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    db.init_db()
    norm = phone_analyzer.normalize_phone(req.phone)
    if len(norm) < 6:
        raise HTTPException(422, "Please provide a full phone number to report.")
    saved = db.upsert_phone_report(norm, req.scam_type.value, pii.redact(req.note))
    return {"status": "reported", "record": saved}


@app.post("/v1/analyze/context", response_model=Verdict)
def analyze_context(ev: ContextEvent, request: Request) -> Verdict:
    """Analyze phone-call + banking-app + OTP behavioral context (zero call audio recorded)."""
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    t0 = time.perf_counter()
    v = context_fusion.analyze(ev)
    db.log_analysis("context", v.risk.value, v.tier_used, v.scam_type.value, (time.perf_counter() - t0) * 1000)
    return v


@app.post("/v1/analyze/call_live", response_model=LiveCallCoaching)
def analyze_live_call(req: LiveCallRequest, request: Request) -> LiveCallCoaching:
    """Opt-in live speakerphone transcript analyzer returning instant coaching + what to say."""
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    res = cascade.analyze_live_call(
        transcript=req.transcript,
        lang=req.lang,
        call_duration_sec=req.call_duration_sec,
        unknown_caller=req.unknown_caller,
    )
    db.log_analysis("call_live", res.risk.value, 1, res.scam_type.value, res.latency_ms)
    return res


@app.post("/v1/feedback")
def submit_feedback(req: FeedbackRequest, request: Request) -> dict:
    """Human-in-the-loop feedback: stores PII-redacted mistake reports in SQLite for retraining."""
    security.check_auth_and_rate_limit(request, ai_heavy=False)
    db.init_db()
    row_id = db.save_feedback(
        redacted_input=pii.redact(req.input_preview),
        predicted_risk=req.predicted_risk.value,
        user_says_is_scam=req.user_says_is_scam,
        note=pii.redact(req.note),
    )
    return {"status": "saved", "id": row_id, "message": "Thank you! Feedback will improve Pause."}


async def _read_upload(file: UploadFile, allowed: set[str], kind: str) -> tuple[bytes, str]:
    mime = (file.content_type or "").lower()
    if mime not in allowed:
        raise HTTPException(415, f"Unsupported file type: {mime}")
    data = await file.read()
    if len(data) > MAX_UPLOAD:
        raise HTTPException(413, "File is too large (max 15 MB)")
    valid = security.looks_like_valid_image(data) if kind == "image" else security.looks_like_valid_audio(data)
    if not valid:
        raise HTTPException(415, f"File contents do not match a valid {kind} file.")
    return data, mime


def _media(data: bytes, mime: str, kind: str) -> Verdict:
    t0 = time.perf_counter()
    try:
        v = cascade.analyze_media(data, mime, kind)
    except cascade.LlmUnavailable as exc:
        raise HTTPException(503, f"AI check is temporarily unavailable: {exc}") from exc
    db.log_analysis(kind, v.risk.value, v.tier_used, v.scam_type.value, (time.perf_counter() - t0) * 1000)
    return v


@app.post("/v1/analyze/image", response_model=Verdict)
async def analyze_image(request: Request, file: UploadFile = File(...)) -> Verdict:
    security.check_auth_and_rate_limit(request, ai_heavy=True)
    data, mime = await _read_upload(file, IMAGE_TYPES, "image")
    return _media(data, mime, "image")


@app.post("/v1/analyze/audio", response_model=Verdict)
async def analyze_audio(request: Request, file: UploadFile = File(...)) -> Verdict:
    security.check_auth_and_rate_limit(request, ai_heavy=True)
    data, mime = await _read_upload(file, AUDIO_TYPES, "audio")
    return _media(data, mime, "audio")
