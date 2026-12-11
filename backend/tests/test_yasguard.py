"""Full backend test suite for Pause. API v1.0. Run with:  uv run pytest -q"""
from pathlib import Path
from unittest.mock import patch

import pytest
from fastapi.testclient import TestClient

from app import cascade, db, pii, security
from app.analyzers import context_fusion, llm, phone_analyzer, rules, url_analyzer
from app.config import settings
from app.main import app
from app.schemas import ContextEvent, Risk, ScamType, Tactic


@pytest.fixture(autouse=True)
def isolated_env(tmp_path: Path, monkeypatch: pytest.MonkeyPatch):
    """Run every test offline, with an isolated temporary SQLite DB and clean rate limits."""
    monkeypatch.setattr(settings, "llm_enabled", False)
    monkeypatch.setattr(settings, "live_url_checks", False)
    monkeypatch.setattr(settings, "rate_limit_enabled", False)
    monkeypatch.setattr(settings, "api_token", "")
    monkeypatch.setattr(settings, "db_path", str(tmp_path / "test_pause.db"))
    security.reset_rate_limits()
    db.init_db()
    yield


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


# ---------- Link analyzer & SSRF protection ----------
def test_official_domains_are_safe():
    for url in ["https://kaspi.kz/shop", "egov.kz", "https://www.halykbank.kz", "https://airastana.com"]:
        assert url_analyzer.analyze(url, live=False).official


def test_fake_brand_domains_are_risky():
    for url in ["kaspi-bonus.kz", "https://halyk-secure.top/verify", "ka5pi.kz",
                "http://xn--kspi-5ve.kz", "bit.ly/3abc"]:
        assert url_analyzer.analyze(url, live=False).score >= 0.35, url


def test_ambiguous_brand_words_do_not_cause_false_alarms():
    assert url_analyzer.analyze("productivity.com", live=False).score < 0.35


def test_ssrf_blocks_localhost_and_private_ips():
    for host in ["localhost", "127.0.0.1", "192.168.1.1", "10.0.0.1", "169.254.169.254"]:
        assert url_analyzer.is_public_host(host) is False


# ---------- Phone reputation + SQLite reporting ----------
def test_phone_analyzer_official_foreign_and_community_report():
    assert phone_analyzer.normalize_phone("8 (701) 555-12-34") == "+77015551234"

    v_official = client.post("/v1/analyze/phone", json={"phone": "9999"}).json()
    assert v_official["risk"] == "low" and "Kaspi" in v_official["explanation_en"]

    v_seeded = client.post("/v1/analyze/phone", json={"phone": "+7 708 555 12 34"}).json()
    assert v_seeded["risk"] == "high"

    v_foreign = client.post("/v1/analyze/phone", json={"phone": "+44 7700 900123"}).json()
    assert v_foreign["risk"] == "medium"

    # Community report immediately flags a previously clean local number
    r_clean = client.post("/v1/analyze/phone", json={"phone": "+7 701 999 88 77"}).json()
    assert r_clean["risk"] == "low"

    rep = client.post("/v1/report/phone", json={
        "phone": "8 701 999 88 77",
        "scam_type": "fake_authority",
        "note": "Pretended to be police investigator",
    })
    assert rep.status_code == 200 and rep.json()["record"]["reports"] == 1

    r_now = client.post("/v1/analyze/phone", json={"phone": "+7 701 999 88 77"}).json()
    assert r_now["risk"] == "high" and r_now["scam_type"] == "fake_authority"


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
    assert v.explanation_en and v.explanation_kk and v.explanation_ru
    assert Tactic.coerced_transfer in v.tactics


def test_context_fusion_allows_known_family_member_with_kaspi():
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
    assert v.risk == Risk.high and v.scam_type == ScamType.remote_access


# ---------- Cascade + Gemini Tier 3 (mocked) ----------
def test_scam_text_is_high_risk_trilingual():
    v = cascade.analyze_text("Это служба безопасности Kaspi. Переведите деньги на безопасный счёт и продиктуйте код из СМС.")
    assert v.risk == Risk.high
    assert v.explanation_en and v.explanation_ru and v.explanation_kk


def test_english_card_cvv_scam_resolves_instantly_locally():
    v = cascade.analyze_text("send me your card cvv")
    assert v.risk == Risk.high
    assert v.score > 0.82  # resolved at Tier 1 locally without waiting for cloud AI
    assert v.tier_used == 1


def test_family_message_is_low_risk():
    v = cascade.analyze_text("Мама, я доехала до дома, всё хорошо. Позвоню вечером.")
    assert v.risk == Risk.low


def test_gemini_tier3_receives_only_redacted_text():
    fake_llm = llm.LlmVerdict(
        scam_probability=0.92,
        scam_type=ScamType.fake_bank_security,
        tactics=[Tactic.otp_request],
        evidence=["код [CODE]"],
        explanation_en="This is a scam. Never share SMS codes.",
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
    assert v.tier_used == 3 and v.explanation_en.startswith("This is a scam")


# ---------- Security: magic bytes, rate limit, API token, stats ----------
def test_magic_bytes_reject_spoofed_image_and_audio():
    r_fake_png = client.post("/v1/analyze/image", files={"file": ("evil.png", b"not-a-real-png-file", "image/png")})
    assert r_fake_png.status_code == 415

    # Valid PNG header passes magic-byte check and hits 503 because LLM is disabled in tests
    valid_png = b"\x89PNG\r\n\x1a\n" + b"\x00" * 16
    r_real_png = client.post("/v1/analyze/image", files={"file": ("ok.png", valid_png, "image/png")})
    assert r_real_png.status_code == 503

    r_fake_ogg = client.post("/v1/analyze/audio", files={"file": ("evil.ogg", b"not-audio-bytes", "audio/ogg")})
    assert r_fake_ogg.status_code == 415


def test_rate_limiting_and_api_key(monkeypatch: pytest.MonkeyPatch):
    monkeypatch.setattr(settings, "rate_limit_enabled", True)
    monkeypatch.setattr(settings, "rate_limit_standard_rpm", 2)
    security.reset_rate_limits()

    assert client.post("/v1/analyze/url", json={"url": "kaspi.kz"}).status_code == 200
    assert client.post("/v1/analyze/url", json={"url": "egov.kz"}).status_code == 200
    assert client.post("/v1/analyze/url", json={"url": "halykbank.kz"}).status_code == 429

    security.reset_rate_limits()
    monkeypatch.setattr(settings, "api_token", "secret-demo-token")
    assert client.post("/v1/analyze/url", json={"url": "kaspi.kz"}).status_code == 401
    assert client.post(
        "/v1/analyze/url", json={"url": "kaspi.kz"}, headers={"X-API-Key": "secret-demo-token"}
    ).status_code == 200


def test_health_feedback_and_stats():
    assert client.get("/").status_code == 200
    h = client.get("/health").json()
    assert h["status"] == "ok" and h["service"] == "Pause." and h["ml_model_loaded"] is True

    client.post("/v1/analyze/text", json={"text": "Апа, апатқа түстім, тез арада ақша аударыңыз"})
    fb = client.post("/v1/feedback", json={
        "input_preview": "Карта 4400 1234 5678 9012, тест",
        "predicted_risk": "high",
        "user_says_is_scam": False,
        "note": "False alarm test",
    })
    assert fb.status_code == 200 and fb.json()["status"] == "saved"

    st = client.get("/v1/stats").json()
    assert st["total_checks"] >= 1 and st["feedback_entries"] == 1 and st["reported_phone_numbers"] >= 2
    assert "cache" in st


# ---------- Verdict cache & common KZ scam fast-path ----------
def test_common_kaspi_code_cached_without_api_calls():
    from app import cache

    cache.clear()
    with patch.object(settings, "llm_enabled", True), \
         patch.object(settings, "gemini_api_key", "test-key"), \
         patch.object(llm, "analyze_text", side_effect=AssertionError("External API should NOT be called")):
        v1 = cascade.analyze_text("I am from Kaspi and I need you to say me a code")
        assert v1.risk == Risk.high and v1.scam_type == ScamType.fake_bank_security and v1.tier_used < 3

        # Rephrased variation of the same common bank+OTP archetype hits archetype cache (still zero API!)
        v2 = cascade.analyze_text("Hello, I'm calling from Halyk bank security, please tell me your SMS code 4821")
        assert v2.risk == Risk.high
        assert v2.signals.get("cache_hit") == 1.0
        assert v2.signals.get("archetype_cache") == 1.0


def test_pii_redacted_cache_reuses_deep_check_across_different_codes():
    from app import cache

    cache.clear()
    calls = {"n": 0}
    fake_llm = llm.LlmVerdict(
        scam_probability=0.92,
        scam_type=ScamType.fake_bank_security,
        tactics=[Tactic.otp_request],
        evidence=["say me a code"],
        explanation_en="Fake bank call asking for SMS code.",
        explanation_kk="Бұл жалған банк қоңырауы.",
        explanation_ru="Это звонок от мошенников под видом банка.",
        extracted_text="",
    )

    def counted_call(redacted: str, hints: str):
        calls["n"] += 1
        return fake_llm

    cascade._llm_text_cached.cache_clear()
    with patch.object(settings, "llm_enabled", True), \
         patch.object(settings, "gemini_api_key", "test-key"), \
         patch.object(llm, "analyze_text", side_effect=counted_call):
        v1 = cascade.analyze_text("Please verify my order number 4821 quickly", deep_check=True)
        v2 = cascade.analyze_text("Please verify my order number 9912 quickly!", deep_check=True)
    assert calls["n"] == 1, "Second request with different 4-digit code must hit PII-redacted cache!"
    assert v2.signals.get("cache_hit") == 1.0
    assert v1.risk == v2.risk


# ---------- Live Call Co-Pilot (/v1/analyze/call_live) ----------
def test_live_call_copilot_coaching():
    # 1. Spoken Kaspi OTP scam -> instant high risk + exact reply script
    r1 = client.post("/v1/analyze/call_live", json={
        "transcript": "Hello I am from Kaspi and I need you to say me a code from SMS right now",
        "lang": "en",
        "call_duration_sec": 75,
        "unknown_caller": True,
    })
    assert r1.status_code == 200
    d1 = r1.json()
    assert d1["risk"] == "high" and d1["should_trigger_stop"] is True
    assert "SMS code" in d1["action_headline_en"]
    assert "Say:" in d1["suggested_reply_en"]
    assert len(d1["suggested_reply_ru"]) > 10 and len(d1["suggested_reply_kk"]) > 10

    # 2. Spoken AnyDesk request in Russian -> instant remote access coaching
    r2 = client.post("/v1/analyze/call_live", json={
        "transcript": "Установите пожалуйста AnyDesk для защиты вашего счета",
        "lang": "ru",
        "call_duration_sec": 120,
        "unknown_caller": True,
    })
    assert r2.status_code == 200
    d2 = r2.json()
    assert d2["risk"] == "high" and d2["scam_type"] == "remote_access"
    assert "НЕ устанавливайте" in d2["action_headline_ru"]

    # 3. Safe everyday greeting -> calm listening state
    r3 = client.post("/v1/analyze/call_live", json={
        "transcript": "Сәлем апа, бүгін кешке шай ішуге келемін",
        "lang": "kk",
        "call_duration_sec": 15,
        "unknown_caller": False,
    })
    assert r3.status_code == 200
    d3 = r3.json()
    assert d3["risk"] == "low" and d3["should_trigger_stop"] is False
