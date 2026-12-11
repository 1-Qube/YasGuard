"""The 'Verdict' is the single answer format every client (Android, Web, tests) receives."""
from enum import Enum

from pydantic import BaseModel, Field


class Risk(str, Enum):
    low = "low"        # sage: looks safe
    medium = "medium"  # coral/caution: be careful
    high = "high"      # coral/stop: possible scam


class ScamType(str, Enum):
    fake_bank_security = "fake_bank_security"      # "bank security service", "safe account"
    fake_authority = "fake_authority"              # police, KNB, AFM, National Bank
    relative_in_trouble = "relative_in_trouble"    # "mom, I had an accident"
    social_payment = "social_payment"              # pension, benefits, eGov payouts
    operator_sim = "operator_sim"                  # "your SIM / number will be blocked"
    marketplace_delivery = "marketplace_delivery"  # OLX, Krisha, Kazpost, parcels
    account_takeover = "account_takeover"          # "vote for my niece", code theft
    investment = "investment"                      # fake investing, crypto, deepfake celebs
    remote_access = "remote_access"                # AnyDesk, RustDesk
    prize_lottery = "prize_lottery"                # "you won a prize"
    job_dropper = "job_dropper"                    # easy job, rent your card
    other = "other"
    none = "none"                                  # not a scam


class Tactic(str, Enum):
    urgency = "urgency"
    authority = "authority"
    secrecy = "secrecy"
    payment_request = "payment_request"
    otp_request = "otp_request"
    personal_data_request = "personal_data_request"
    remote_access = "remote_access"
    suspicious_link = "suspicious_link"
    too_good_to_be_true = "too_good_to_be_true"
    emotional_pressure = "emotional_pressure"
    coerced_transfer = "coerced_transfer"          # Context Fusion: call + bank app / OTP
    suspicious_caller = "suspicious_caller"        # Reported or spoof-prone phone number


class LinkReport(BaseModel):
    url: str
    domain: str
    score: float = Field(ge=0, le=1)
    reasons: list[str] = []
    official: bool = False
    resolved_url: str | None = None
    domain_age_days: int | None = None


class Verdict(BaseModel):
    risk: Risk
    score: float = Field(ge=0, le=1, description="Probability that this is a scam")
    scam_type: ScamType = ScamType.none
    tactics: list[Tactic] = []
    evidence: list[str] = Field(default=[], description="Phrases or signals that triggered the verdict")
    explanation_en: str = ""
    explanation_kk: str
    explanation_ru: str
    action: str = Field(description="What the elderly user should do")
    links: list[LinkReport] = []
    extracted_text: str | None = Field(default=None, description="Text read from a screenshot or voice message")
    tier_used: int = Field(description="0=rules/url/phone, 1=local ML, 3=Deep AI")
    signals: dict[str, float] = Field(default={}, description="Score of each AI component, for transparency")
    redacted_preview: str | None = Field(default=None, description="PII-masked text (privacy proof)")


class TextRequest(BaseModel):
    text: str = Field(min_length=1, max_length=5000)
    source: str | None = Field(default=None, description="e.g. sms, whatsapp, telegram")
    deep_check: bool = Field(default=False, description="Always run Deep AI analysis, even if cheap tiers are sure")


class UrlRequest(BaseModel):
    url: str = Field(min_length=3, max_length=2000)


class PhoneRequest(BaseModel):
    phone: str = Field(min_length=3, max_length=40, description="Phone number or shortcode (e.g. +7 701..., 1414)")


class PhoneReportRequest(BaseModel):
    phone: str = Field(min_length=5, max_length=40)
    scam_type: ScamType = ScamType.other
    note: str = Field(default="", max_length=300)


class ContextEvent(BaseModel):
    """Behavioral signals during/right after a phone call (NO audio is ever recorded)."""
    unknown_caller: bool = True
    foreign_or_voip: bool = False
    reported_number: bool = False
    call_duration_sec: int = Field(default=0, ge=0, le=7200)
    bank_app_opened_during_call: bool = False
    bank_app_opened_after_call: bool = False
    otp_sms_arrived_during_call: bool = False
    remote_access_app_opened: bool = False
    remote_access_app_installed: bool = False
    repeated_unknown_calls: int = Field(default=0, ge=0, le=20)
    bank_app_name: str | None = Field(default=None, description="e.g. Kaspi.kz, Halyk, AnyDesk")


class FeedbackRequest(BaseModel):
    """Human-in-the-loop feedback when a user or family member thinks a verdict was wrong."""
    input_preview: str = Field(min_length=1, max_length=500)
    predicted_risk: Risk
    user_says_is_scam: bool
    note: str = Field(default="", max_length=300)


class LiveCallRequest(BaseModel):
    """Opt-in live speakerphone transcript chunk analyzed in real time (zero audio stored)."""
    transcript: str = Field(min_length=1, max_length=5000)
    lang: str = Field(default="en", pattern="^(en|ru|kk)$")
    call_duration_sec: int = Field(default=0, ge=0, le=7200)
    unknown_caller: bool = True


class LiveCallCoaching(BaseModel):
    """Real-time coaching response telling the user what the caller is trying and what to say/do."""
    risk: Risk
    score: float = Field(ge=0, le=1)
    scam_type: ScamType = ScamType.none
    tactics: list[Tactic] = []
    evidence: list[str] = []
    action_headline_en: str
    action_headline_ru: str
    action_headline_kk: str
    suggested_reply_en: str
    suggested_reply_ru: str
    suggested_reply_kk: str
    coaching_tip_en: str
    coaching_tip_ru: str
    coaching_tip_kk: str
    should_trigger_stop: bool = False
    cache_hit: bool = False
    latency_ms: float = 0.0
