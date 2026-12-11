"""Settings loaded from environment variables or backend/.env."""
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

BACKEND_DIR = Path(__file__).resolve().parent.parent
MODEL_PATH = BACKEND_DIR / "models" / "text_model.joblib"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=BACKEND_DIR / ".env", extra="ignore")

    # Gemini multimodal & Tier 3 reasoner
    gemini_api_key: str = ""
    gemini_model: str = "gemini-3.5-flash-lite"
    llm_enabled: bool = True

    # Cascade thresholds: if cheap local tiers are this confident, skip Gemini
    safe_below: float = 0.25
    scam_above: float = 0.82

    # Live URL intelligence (shortener expansion + RDAP domain age)
    live_url_checks: bool = True

    # SQLite database path (mount a persistent volume here on Railway/Render)
    db_path: str = str(BACKEND_DIR / "data" / "pause.db")

    # Security & quota protection
    rate_limit_enabled: bool = True
    rate_limit_standard_rpm: int = 60  # local ML/rules endpoints per IP per minute
    rate_limit_ai_rpm: int = 12        # Gemini multimodal / deep_check per IP per minute
    api_token: str = ""                # optional X-API-Key guard for production
    allowed_origins: str = "*"         # comma-separated origins in production

    @property
    def llm_available(self) -> bool:
        return self.llm_enabled and bool(self.gemini_api_key)

    @property
    def cors_origins(self) -> list[str]:
        if self.allowed_origins.strip() == "*":
            return ["*"]
        return [o.strip() for o in self.allowed_origins.split(",") if o.strip()]


settings = Settings()
