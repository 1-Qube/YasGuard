"""YasGuard API. Start it with:  uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
Web demo & booth simulator:  http://localhost:8000/
Interactive API docs:        http://localhost:8000/docs
"""
import json
import logging
from datetime import datetime, timezone
from pathlib import Path

from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse

from app import cascade, pii
from app.analyzers import context_fusion, text_model
from app.config import BACKEND_DIR, settings
from app.schemas import ContextEvent, FeedbackRequest, TextRequest, UrlRequest, Verdict

logging.basicConfig(level=logging.INFO)
app = FastAPI(
    title="YasGuard API",
    version="0.2.0",
    description="AI scam detection for elderly people in Kazakhstan (Kazakh / Russian / mixed).",
)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

STATIC_INDEX = Path(__file__).resolve().parent / "static" / "index.html"
FEEDBACK_FILE = BACKEND_DIR / "data" / "feedback.jsonl"

MAX_UPLOAD = 15 * 1024 * 1024  # 15 MB
IMAGE_TYPES = {"image/png", "image/jpeg", "image/webp", "image/heic"}
AUDIO_TYPES = {
    "audio/ogg", "audio/mpeg", "audio/mp4", "audio/aac", "audio/wav", "audio/x-wav",
    "audio/webm", "audio/amr", "audio/3gpp", "audio/opus", "audio/m4a", "audio/x-m4a",
}


@app.get("/", include_in_schema=False)
def web_demo():
    if STATIC_INDEX.exists():
        return FileResponse(STATIC_INDEX)
    return {"service": "YasGuard API", "docs": "/docs"}


@app.get("/health")
def health() -> dict:
    return {
        "status": "ok",
        "ml_model_loaded": text_model.is_loaded(),
        "ml_model": text_model.info(),
        "fusion_model": context_fusion.load_weights().get("meta", {}),
        "llm_available": settings.llm_available,
        "llm_model": settings.gemini_model,
    }


@app.post("/v1/analyze/text", response_model=Verdict)
def analyze_text(req: TextRequest) -> Verdict:
    return cascade.analyze_text(req.text, deep_check=req.deep_check)


@app.post("/v1/analyze/url", response_model=Verdict)
def analyze_url(req: UrlRequest) -> Verdict:
    return cascade.analyze_url(req.url)


@app.post("/v1/analyze/context", response_model=Verdict)
def analyze_context(ev: ContextEvent) -> Verdict:
    """Analyze phone-call + banking-app + OTP behavioral context (no call audio recorded)."""
    return context_fusion.analyze(ev)


@app.post("/v1/feedback")
def submit_feedback(req: FeedbackRequest) -> dict:
    """Human-in-the-loop feedback: stores redacted mistake reports for future retraining."""
    FEEDBACK_FILE.parent.mkdir(parents=True, exist_ok=True)
    record = {
        "timestamp": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "redacted_input": pii.redact(req.input_preview),
        "predicted_risk": req.predicted_risk.value,
        "user_says_is_scam": req.user_says_is_scam,
        "note": req.note,
    }
    with FEEDBACK_FILE.open("a", encoding="utf-8") as f:
        f.write(json.dumps(record, ensure_ascii=False) + "\n")
    return {"status": "saved", "message": "Thank you! Feedback will improve YasGuard."}


async def _read_upload(file: UploadFile, allowed: set[str]) -> tuple[bytes, str]:
    mime = (file.content_type or "").lower()
    if mime not in allowed:
        raise HTTPException(415, f"Unsupported file type: {mime}")
    data = await file.read()
    if len(data) > MAX_UPLOAD:
        raise HTTPException(413, "File is too large (max 15 MB)")
    return data, mime


def _media(data: bytes, mime: str, kind: str) -> Verdict:
    try:
        return cascade.analyze_media(data, mime, kind)
    except cascade.LlmUnavailable as exc:
        raise HTTPException(503, f"AI check is temporarily unavailable: {exc}") from exc


@app.post("/v1/analyze/image", response_model=Verdict)
async def analyze_image(file: UploadFile = File(...)) -> Verdict:
    data, mime = await _read_upload(file, IMAGE_TYPES)
    return _media(data, mime, "image")


@app.post("/v1/analyze/audio", response_model=Verdict)
async def analyze_audio(file: UploadFile = File(...)) -> Verdict:
    data, mime = await _read_upload(file, AUDIO_TYPES)
    return _media(data, mime, "audio")
