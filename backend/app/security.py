"""Production security guards for Pause. API.

1. Sliding-window per-IP rate limiter (protects the free Gemini tier from quota exhaustion).
2. Optional X-API-Key header check (enabled when API_TOKEN is set in .env / cloud env vars).
3. Magic-byte file validation for uploaded screenshots and audio clips (never trust MIME headers alone).
"""
import time
from collections import defaultdict, deque

from fastapi import HTTPException, Request

from app.config import settings

# bucket_key -> timestamps of requests in the last 60 seconds
_BUCKETS: dict[str, deque[float]] = defaultdict(deque)


def reset_rate_limits() -> None:
    _BUCKETS.clear()


def _client_ip(request: Request) -> str:
    fwd = request.headers.get("x-forwarded-for")
    if fwd:
        return fwd.split(",")[0].strip()
    return request.client.host if request.client else "unknown"


def check_auth_and_rate_limit(request: Request, ai_heavy: bool = False) -> None:
    if settings.api_token:
        supplied = request.headers.get("x-api-key", "")
        if supplied != settings.api_token:
            raise HTTPException(401, "Invalid or missing X-API-Key")

    if not settings.rate_limit_enabled:
        return

    ip = _client_ip(request)
    limit = settings.rate_limit_ai_rpm if ai_heavy else settings.rate_limit_standard_rpm
    key = f"{'ai' if ai_heavy else 'std'}:{ip}"
    now = time.monotonic()
    q = _BUCKETS[key]
    while q and now - q[0] > 60.0:
        q.popleft()
    if len(q) >= limit:
        raise HTTPException(
            429,
            f"Too many requests ({limit}/min limit). Please wait a moment and try again.",
        )
    q.append(now)


def looks_like_valid_image(data: bytes) -> bool:
    """Verify actual image magic bytes (PNG, JPEG, WEBP, HEIC/HEIF)."""
    if len(data) < 12:
        return False
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return True
    if data.startswith(b"\xff\xd8\xff"):
        return True
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return True
    if data[4:8] == b"ftyp" and any(b in data[8:16] for b in (b"heic", b"heix", b"mif1", b"msf1")):
        return True
    return False


def looks_like_valid_audio(data: bytes) -> bool:
    """Verify actual audio magic bytes (OGG/Opus, MP3, WAV, M4A/MP4/3GP, WEBM, AMR, AAC)."""
    if len(data) < 8:
        return False
    if data.startswith(b"OggS"):                     # WhatsApp/Telegram voice notes (.ogg/.opus)
        return True
    if data.startswith(b"ID3") or (data[0] == 0xFF and (data[1] & 0xE0) == 0xE0):  # MP3 / ADTS AAC
        return True
    if data[:4] == b"RIFF" and data[8:12] == b"WAVE":  # WAV
        return True
    if data[4:8] == b"ftyp":                          # M4A / MP4 / 3GP call recordings
        return True
    if data.startswith(b"\x1a\x45\xdf\xa3"):          # WebM / Matroska
        return True
    if data.startswith(b"#!AMR"):                     # Android AMR call recordings
        return True
    if data.startswith(b"fLaC"):                      # FLAC
        return True
    return False
