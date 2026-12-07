# Production container for Pause. API (deployable to Railway, Render, or Fly.io)
FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PORT=8000

WORKDIR /app

# Install uv for fast, reproducible dependency installation from uv.lock
COPY --from=ghcr.io/astral-sh/uv:latest /uv /usr/local/bin/uv

COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev

COPY app ./app
COPY data ./data
COPY ml ./ml
COPY models ./models

# Pre-train the lightweight KazScam & Context Fusion models at image build time (~2 seconds)
RUN uv run python -m ml.train && uv run python -m ml.train_fusion

EXPOSE 8000

CMD ["sh", "-c", "uv run uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000}"]
