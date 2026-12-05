"""Run all tests:  uv run pytest -q"""
from unittest.mock import patch

from fastapi.testclient import TestClient

from app import cascade, pii
from app.analyzers import context_fusion, llm, rules, url_analyzer
from app.config import settings
from app.main import app
from app.schemas import ContextEvent, Risk, ScamType, Tactic

settings.llm_enabled = False  # default: offline so tests never spend Gemini quota
client = TestClient(app)


# ---------- PII redaction ----------
def test_redacts_card_phone_iin_and_code_but_keeps_amounts():
    text = "Карта 4400 4301 2345 6789, ИИН 650101400123, тел +7 701 123 45 67, код 4821, сумма 50000"
    out = pii.redact(text)
    assert "4400" not in out and "650101400123" not in out and "701" not in out
    assert "[CARD]" in out and "[IIN]" in out and "[PHONE]" in out and "[CODE]" in out
    assert "50000" in out


# ---------- Rules ----------
def test_rules_detect_otp_and_authority_ru():
    r = rules.analyze("Служба безопасности банка. Продиктуйте код из СМС, срочно!")
    assert Tactic.otp_request in r.tactics and Tactic.authority in r.tactics
    assert r.score > 0.7


def test_rules_detect_kazakh():
    r = rules.analyze("Ешкімге айтпаңыз, SMS кодты айтыңыз, тез арада")
    assert {Tactic.secrecy, Tactic.otp_request, Tactic.urgency} <= set(r.tactics)


def test_kazakh_nazar_audarynyz_is_not_payment_request():
    r = rules.analyze("Назар аударыңыз! Алаяқтар банк атынан қоңырау шалады. Kaspi ешқашан SMS кодты сұрамайды.")
    assert Tactic.payment_request not in r.tactics
    assert r.safety_phrase and r.score < 0.2


def test_real_bank_otp_message_is_not_flagged_by_rules():
    r = rules.analyze("Kaspi.kz: Код для входа 4821. Никому не сообщайте этот код.")
    assert r.safety_phrase and r.score < 0.2


# ---------- Link analyzer ----------
def test_official_domains_are_safe():
    for url in ["https://kaspi.kz/shop", "egov.kz", "https://www.halykbank.kz", "https://airastana.com"]:
        assert url_analyzer.analyze(url).official


def test_fake_brand_domains_are_risky():
    for url in ["kaspi-bonus.kz", "https://halyk-secure.top/verify", "ka5pi.kz",
                "http://xn--kspi-5ve.kz", "bit.ly/3abc"]:
        assert url_analyzer.analyze(url).score >= 0.35, url


def test_ambiguous_brand_words_do_not_cause_false_alarms():
    assert url_analyzer.analyze("productivity.com").score < 0.35


# ---------- Context Fusion ML ----------
def test_context_fusion_catches_unknown_call_with_kaspi_and_otp():
    v = context_fusion.analyze(ContextEvent(
        unknown_caller=True,
        foreign_or_voip=True,
        call_duration_sec=240,
        bank_app_opened_during_call=True,
        otp_sms_arrived_during_call=True,
        bank_app_name="Kaspi.kz",
    ))
    assert v.risk == Risk.high
    assert Tactic.coerced_transfer in v.tactics
    assert any("Kaspi.kz" in e for e in v.evidence)


def test_context_fusion_allows_known_family_member_with_kaspi():
    """Calling your son/daughter and opening Kaspi to send lunch money must NOT trigger a scam alert."""
    v = context_fusion.analyze(ContextEvent(
        unknown_caller=False,
        call_duration_sec=180,
        bank_app_opened_during_call=True,
        bank_app_name="Kaspi.kz",
    ))
    assert v.risk == Risk.low


def test_context_fusion_catches_anydesk_from_stranger():
    v = context_fusion.analyze(ContextEvent(
        unknown_caller=True,
        call_duration_sec=300,
        remote_access_app_opened=True,
        remote_access_app_installed=True,
        bank_app_name="AnyDesk",
    ))
    assert v.risk == Risk.high
    assert v.scam_type == ScamType.remote_access


# ---------- Cascade + Gemini Tier 3 (mocked) ----------
def test_scam_text_is_high_risk():
    v = cascade.analyze_text("Это служба безопасности Kaspi. Переведите деньги на безопасный счёт и продиктуйте код из СМС.")
    assert v.risk == Risk.high
    assert v.explanation_ru and v.explanation_kk


def test_family_message_is_low_risk():
    v = cascade.analyze_text("Мама, я доехала до дома, всё хорошо. Позвоню вечером.")
    assert v.risk == Risk.low


def test_gemini_tier3_receives_only_redacted_text():
    fake_llm = llm.LlmVerdict(
        scam_probability=0.92,
        scam_type=ScamType.fake_bank_security,
        tactics=[Tactic.otp_request],
        evidence=["код [CODE]"],
        explanation_kk="Бұл алаяқтар.",
        explanation_ru="Это мошенники.",
        extracted_text="",
    )
    seen = {}

    def fake_call(redacted: str, hints: str):
        seen["text"] = redacted
        return fake_llm

    cascade._llm_text_cached.cache_clear()
    with patch.object(settings, "llm_enabled", True), \
         patch.object(settings, "gemini_api_key", "test-key"), \
         patch.object(llm, "analyze_text", side_effect=fake_call):
        v = cascade.analyze_text("Моя карта 4400 1234 5678 9012, код 5591, проверьте срочно", deep_check=True)
    assert "4400" not in seen["text"] and "[CARD]" in seen["text"] and "[CODE]" in seen["text"]
    assert v.tier_used == 3
    assert "llm" in v.signals


# ---------- FastAPI endpoints ----------
def test_health_and_web_demo():
    assert client.get("/").status_code == 200
    h = client.get("/health").json()
    assert h["status"] == "ok" and h["ml_model_loaded"] is True


def test_api_text_url_context_endpoints():
    r1 = client.post("/v1/analyze/text", json={"text": "Апа, апатқа түстім, тез арада ақша аударыңыз"})
    assert r1.status_code == 200 and r1.json()["risk"] in {"medium", "high"}

    r2 = client.post("/v1/analyze/url", json={"url": "kaspi-verify.online"})
    assert r2.status_code == 200 and r2.json()["risk"] != "low"

    r3 = client.post("/v1/analyze/context", json={
        "unknown_caller": True, "bank_app_opened_during_call": True,
        "otp_sms_arrived_during_call": True, "call_duration_sec": 200, "bank_app_name": "Kaspi.kz",
    })
    assert r3.status_code == 200 and r3.json()["risk"] == "high"


def test_image_without_llm_returns_503():
    r = client.post("/v1/analyze/image", files={"file": ("a.png", b"fake", "image/png")})
    assert r.status_code == 503
