"""Settings loaded from environment variables or the backend/.env file."""
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

BACKEND_DIR = Path(__file__).resolve().parent.parent
MODEL_PATH = BACKEND_DIR / "models" / "text_model.joblib"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=BACKEND_DIR / ".env", extra="ignore")

    gemini_api_key: str = ""
    gemini_model: str = "gemini-3.8-flash"
    llm_enabled: bool = True

    # Cascade thresholds: if the cheap tiers are this sure, we skip Gemini.
    safe_below: float = 0.25
    scam_above: float = 0.82

    @property
    def llm_available(self) -> bool:
        return self.llm_enabled and bool(self.gemini_api_key)


settings = Settings()
