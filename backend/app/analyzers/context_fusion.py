"""Context Fusion Engine: detects live phone scams WITHOUT recording any call audio.

Android blocks third-party apps from reading live phone-call audio. Instead of fighting the OS,
YasGuard watches the BEHAVIOR SEQUENCE around a call:
  Unknown caller + user opens Kaspi/Halyk + SMS OTP arrives +/or AnyDesk opens -> STOP alert!

The weights are trained with scikit-learn (ml/train_fusion.py) and exported to
models/fusion_weights.json AND android/app/src/main/assets/fusion_weights.json so the
exact same ML model runs on-device on the elderly user's phone in < 1 ms offline.
"""
import json
import math
from functools import lru_cache
from pathlib import Path

from app.config import BACKEND_DIR
from app.schemas import ContextEvent, Risk, ScamType, Tactic, Verdict

FUSION_WEIGHTS_PATH = BACKEND_DIR / "models" / "fusion_weights.json"

FEATURE_NAMES = [
    "unknown_caller",
    "foreign_or_voip",
    "reported_number",
    "long_call",
    "bank_app_opened_during_call",
    "bank_app_opened_after_call",
    "otp_sms_arrived_during_call",
    "remote_access_app_opened",
    "remote_access_app_installed",
    "repeated_unknown_calls",
    "unknown_x_bank_during",     # interaction: unknown caller AND bank app during call
    "unknown_x_otp",             # interaction: unknown caller AND OTP code during call
    "unknown_x_remote",          # interaction: unknown caller AND AnyDesk/RustDesk
]

# Fallback defaults if fusion_weights.json has not been generated yet.
_DEFAULT_MODEL = {
    "intercept": -3.2,
    "weights": {
        "unknown_caller": 0.9,
        "foreign_or_voip": 0.6,
        "reported_number": 2.4,
        "long_call": 0.8,
        "bank_app_opened_during_call": 0.4,
        "bank_app_opened_after_call": 0.3,
        "otp_sms_arrived_during_call": 0.5,
        "remote_access_app_opened": 1.2,
        "remote_access_app_installed": 1.5,
        "repeated_unknown_calls": 0.6,
        "unknown_x_bank_during": 2.6,
        "unknown_x_otp": 2.5,
        "unknown_x_remote": 3.0,
    },
    "meta": {"name": "context-fusion-fallback"},
}

FEATURE_LABELS_RU = {
    "unknown_caller": "Звонок с незнакомого номера",
    "foreign_or_voip": "Иностранный номер или звонок в WhatsApp/Telegram",
    "reported_number": "Номер есть в базе жалоб на мошенников",
    "long_call": "Долгий разговор с незнакомцем",
    "bank_app_opened_during_call": "Открыто банковское приложение во время звонка",
    "bank_app_opened_after_call": "Открыто банковское приложение сразу после звонка",
    "otp_sms_arrived_during_call": "Во время звонка пришёл SMS-код подтверждения",
    "remote_access_app_opened": "Открыто приложение удалённого доступа (AnyDesk/RustDesk)",
    "remote_access_app_installed": "Недавно установлено приложение удалённого доступа",
    "repeated_unknown_calls": "Незнакомый номер звонил несколько раз подряд",
    "unknown_x_bank_during": "Незнакомый звонок + открыт банк одновременно",
    "unknown_x_otp": "Незнакомый звонок + пришёл SMS-код",
    "unknown_x_remote": "Незнакомый звонок + удалённый доступ к экрану",
}


def extract_features(ev: ContextEvent) -> dict[str, float]:
    unk = 1.0 if ev.unknown_caller else 0.0
    bank_during = 1.0 if ev.bank_app_opened_during_call else 0.0
    otp = 1.0 if ev.otp_sms_arrived_during_call else 0.0
    remote = 1.0 if (ev.remote_access_app_opened or ev.remote_access_app_installed) else 0.0
    return {
        "unknown_caller": unk,
        "foreign_or_voip": 1.0 if ev.foreign_or_voip else 0.0,
        "reported_number": 1.0 if ev.reported_number else 0.0,
        "long_call": min(ev.call_duration_sec / 300.0, 1.0),
        "bank_app_opened_during_call": bank_during,
        "bank_app_opened_after_call": 1.0 if ev.bank_app_opened_after_call else 0.0,
        "otp_sms_arrived_during_call": otp,
        "remote_access_app_opened": 1.0 if ev.remote_access_app_opened else 0.0,
        "remote_access_app_installed": 1.0 if ev.remote_access_app_installed else 0.0,
        "repeated_unknown_calls": min(ev.repeated_unknown_calls / 3.0, 1.0),
        "unknown_x_bank_during": unk * bank_during,
        "unknown_x_otp": unk * otp,
        "unknown_x_remote": unk * remote,
    }


@lru_cache(maxsize=1)
def load_weights() -> dict:
    if FUSION_WEIGHTS_PATH.exists():
        return json.loads(FUSION_WEIGHTS_PATH.read_text(encoding="utf-8"))
    return _DEFAULT_MODEL


def score_features(feats: dict[str, float], model: dict | None = None) -> tuple[float, dict[str, float]]:
    m = model or load_weights()
    weights = m["weights"]
    z = float(m["intercept"])
    contributions: dict[str, float] = {}
    for name in FEATURE_NAMES:
        val = feats.get(name, 0.0)
        contrib = float(weights.get(name, 0.0)) * val
        z += contrib
        if val > 0 and contrib > 0.15:
            contributions[name] = round(contrib, 3)
    prob = 1.0 / (1.0 + math.exp(-max(-20.0, min(20.0, z))))
    return round(prob, 4), contributions


def analyze(ev: ContextEvent) -> Verdict:
    feats = extract_features(ev)
    prob, contributions = score_features(feats)

    if prob >= 0.70:
        risk = Risk.high
    elif prob >= 0.42:
        risk = Risk.medium
    else:
        risk = Risk.low

    tactics: list[Tactic] = []
    if risk != Risk.low:
        tactics.append(Tactic.coerced_transfer)
    if ev.otp_sms_arrived_during_call and ev.unknown_caller:
        tactics.append(Tactic.otp_request)
    if ev.remote_access_app_opened or ev.remote_access_app_installed:
        tactics.append(Tactic.remote_access)
    if (ev.bank_app_opened_during_call or ev.bank_app_opened_after_call) and ev.unknown_caller:
        tactics.append(Tactic.payment_request)

    if ev.remote_access_app_opened or ev.remote_access_app_installed:
        scam_type = ScamType.remote_access if risk != Risk.low else ScamType.none
    elif risk != Risk.low:
        scam_type = ScamType.fake_bank_security
    else:
        scam_type = ScamType.none

    # Human-readable evidence ordered by strongest ML feature contribution
    sorted_keys = sorted(contributions, key=contributions.get, reverse=True)
    evidence = [FEATURE_LABELS_RU[k] for k in sorted_keys if k in FEATURE_LABELS_RU]
    if ev.bank_app_name and (ev.bank_app_opened_during_call or ev.bank_app_opened_after_call or ev.remote_access_app_opened):
        evidence.insert(0, f"Приложение: {ev.bank_app_name}")

    if risk == Risk.high:
        en = (
            "Stop! Never transfer money or read SMS codes aloud during a call with a stranger. "
            "Hang up and call a family member you trust."
        )
        kk = (
            "ТОҚТАҢЫЗ! Бейтаныс адаммен сөйлесіп тұрғанда ақша аудармаңыз және SMS кодты айтпаңыз. "
            "Тұтқаны қойып, туысыңызға қоңырау шалыңыз!"
        )
        ru = (
            "СТОП! Не переводите деньги и не диктуйте SMS-коды во время звонка с незнакомцем. "
            "Положите трубку и позвоните родным!"
        )
        action = "hang_up_and_call_family"
    elif risk == Risk.medium:
        en = "Be careful. A banking app was opened around an unknown call — slow down and check with family first."
        kk = "Абай болыңыз! Бейтаныс қоңырау кезінде банкке кірдіңіз. Асықпаңыз, алдымен жақындарыңызбен сөйлесіңіз."
        ru = "Осторожно! Вы открыли банк во время или после незнакомого звонка. Не торопитесь, посоветуйтесь с родными."
        action = "do_not_pay_check_with_family"
    else:
        en = "No suspicious call-and-banking activity was detected."
        kk = "Қоңырау кезінде қауіпті әрекет байқалған жоқ."
        ru = "Подозрительных действий во время звонка не обнаружено."
        action = "looks_safe"

    return Verdict(
        risk=risk,
        score=prob,
        scam_type=scam_type,
        tactics=tactics,
        evidence=evidence[:6],
        explanation_en=en,
        explanation_kk=kk,
        explanation_ru=ru,
        action=action,
        tier_used=1,
        signals={"context_fusion_ml": prob, **contributions},
    )
