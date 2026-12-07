"""Phone number reputation analyzer for Kazakhstan & Central Asia.

Checks:
  1. Community-reported scam numbers in SQLite (`db.get_phone_report`).
  2. Official KZ shortcodes (9999 Kaspi, 7111 Halyk, 1414 eGov, 102 Police):
     reminds the user that real banks use these for *outgoing SMS / inbound support*,
     and scammers can spoof caller ID — so always hang up and call back yourself.
  3. Kazakhstani mobile prefixes (+7 700..+7 778) vs. foreign country codes (+44, +380, etc.).
"""
import re

from app import db
from app.schemas import Risk, ScamType, Tactic, Verdict

OFFICIAL_KZ_SHORTCODES: dict[str, str] = {
    "1414": "eGov / Government Contact Center",
    "9999": "Kaspi.kz Official Support",
    "7111": "Halyk Bank Official Support",
    "595": "Freedom Bank Support",
    "505": "Bank CenterCredit Support",
    "7575": "ForteBank Support",
    "7711": "Jusan Bank Support",
    "102": "Police (Kazakhstan)",
    "103": "Ambulance",
    "112": "Emergency Services",
}

# Standard Kazakhstan mobile operator prefixes after +7
KZ_MOBILE_PREFIXES = {
    "700", "701", "702", "705", "706", "707", "708",
    "747", "750", "751", "760", "761", "762", "763", "764",
    "771", "775", "776", "777", "778",
}

KZ_CITY_PREFIXES = {"71", "72"}  # Astana 7172, Almaty 727, etc.


def normalize_phone(raw: str) -> str:
    cleaned = re.sub(r"[^\d+]", "", raw.strip())
    if cleaned.startswith("00"):
        cleaned = "+" + cleaned[2:]
    digits = re.sub(r"\D", "", cleaned)
    # Shortcodes like 1414, 9999, 7111
    if len(digits) <= 5:
        return digits
    # Kazakhstan local 8-7XX-... -> +77XX...
    if len(digits) == 11 and digits.startswith("8") and digits[1] == "7":
        return "+7" + digits[1:]
    if len(digits) == 11 and digits.startswith("7"):
        return "+" + digits
    if len(digits) == 10 and digits.startswith("7"):
        return "+7" + digits
    return "+" + digits if digits else ""


def analyze(raw_phone: str) -> Verdict:
    norm = normalize_phone(raw_phone)
    if not norm:
        return Verdict(
            risk=Risk.medium,
            score=0.5,
            scam_type=ScamType.other,
            evidence=["Could not read the phone number format"],
            explanation_en="Could not read this phone number. Double-check the digits and never share SMS codes.",
            explanation_kk="Нөмірді оқу мүмкін болмады. Цифрларды тексеріңіз және SMS кодты ешкімге айтпаңыз.",
            explanation_ru="Не удалось распознать номер. Проверьте цифры и никому не говорите SMS-коды.",
            action="do_not_pay_check_with_family",
            tier_used=0,
            signals={"phone_check": 0.5},
        )

    # 1. Official Kazakhstani shortcode
    if norm in OFFICIAL_KZ_SHORTCODES:
        org = OFFICIAL_KZ_SHORTCODES[norm]
        return Verdict(
            risk=Risk.low,
            score=0.10,
            scam_type=ScamType.none,
            evidence=[f"Official shortcode: {norm} ({org})"],
            explanation_en=(
                f"{norm} is the official number for {org}. Note: scammers sometimes fake caller ID, "
                "so if someone called you demanding codes or transfers, hang up and dial it yourself."
            ),
            explanation_kk=(
                f"{norm} — {org} ресми нөмірі. Бірақ алаяқтар нөмірді қолдан жасауы мүмкін: "
                "егер код немесе ақша сұраса, тұтқаны қойып өзіңіз қайта шалыңыз."
            ),
            explanation_ru=(
                f"{norm} — официальный номер ({org}). Помните: мошенники умеют подменять номер, "
                "поэтому если у вас просят код или перевод — положите трубку и перезвоните сами."
            ),
            action="looks_safe",
            tier_used=0,
            signals={"official_shortcode": 1.0, "phone_risk": 0.10},
        )

    # 2. Community scam reports database
    report = db.get_phone_report(norm)
    if report:
        count = int(report["reports"])
        score = min(0.98, 0.78 + 0.04 * count)
        stype = ScamType(report["scam_type"]) if report["scam_type"] in ScamType._value2member_map_ else ScamType.other
        ev = [f"Reported as scam {count} time(s) in Pause. community database"]
        if report["last_note"]:
            ev.append(report["last_note"])
        return Verdict(
            risk=Risk.high,
            score=round(score, 4),
            scam_type=stype,
            tactics=[Tactic.suspicious_caller],
            evidence=ev,
            explanation_en=(
                f"Warning: {norm} has been reported {count} time(s) for scam activity. "
                "Do not answer, transfer money, or share any SMS codes."
            ),
            explanation_kk=(
                f"Абай болыңыз! {norm} нөміріне алаяқтық бойынша {count} шағым түскен. "
                "Ақша аудармаңыз және SMS кодты айтпаңыз."
            ),
            explanation_ru=(
                f"Осторожно! На номер {norm} поступило жалоб о мошенничестве: {count}. "
                "Не переводите деньги и не диктуйте SMS-коды."
            ),
            action="hang_up_and_call_family",
            tier_used=0,
            signals={"community_reports": float(count), "phone_risk": round(score, 4)},
        )

    # 3. Structural country / prefix analysis
    is_kz_mobile = norm.startswith("+7") and len(norm) == 12 and norm[2:5] in KZ_MOBILE_PREFIXES
    is_kz_city = norm.startswith("+7") and len(norm) == 12 and norm[2:4] in KZ_CITY_PREFIXES
    is_foreign = norm.startswith("+") and not (is_kz_mobile or is_kz_city)

    if is_foreign:
        return Verdict(
            risk=Risk.medium,
            score=0.55,
            scam_type=ScamType.other,
            tactics=[Tactic.suspicious_caller],
            evidence=[
                f"Foreign / non-Kazakhstan number ({norm})",
                "Kazakhstani banks, police, and eGov never call from foreign numbers",
            ],
            explanation_en=(
                f"{norm} is a foreign number (not Kazakhstan). Real Kazakh banks, police, and eGov "
                "never call from foreign numbers. Hang up if they ask for money or codes."
            ),
            explanation_kk=(
                f"{norm} — шетелдік нөмір. Қазақстан банктері, полиция және eGov шетелдік нөмірден "
                "қоңырау шалмайды. Ақша немесе код сұраса, тұтқаны қойыңыз."
            ),
            explanation_ru=(
                f"{norm} — иностранный номер. Казахстанские банки, полиция и eGov не звонят "
                "с иностранных номеров. Если просят код или деньги — положите трубку."
            ),
            action="do_not_pay_check_with_family",
            tier_used=0,
            signals={"foreign_number": 1.0, "phone_risk": 0.55},
        )

    return Verdict(
        risk=Risk.low,
        score=0.18,
        scam_type=ScamType.none,
        evidence=[f"Kazakhstan number ({norm}) — no scam reports found yet"],
        explanation_en=(
            f"No scam reports found for {norm} yet. Remember: scammers frequently use fresh local numbers, "
            "so hang up if anyone asks for SMS codes, card details, or urgent transfers."
        ),
        explanation_kk=(
            f"{norm} нөмірі бойынша әзірге шағым жоқ. Бірақ алаяқтар жаңа нөмірлерді жиі қолданады: "
            "SMS код немесе ақша сұраса, тұтқаны қойыңыз."
        ),
        explanation_ru=(
            f"Жалоб на номер {norm} пока нет. Но мошенники часто звонят с новых номеров: "
            "если просят SMS-код, данные карты или срочный перевод — положите трубку."
        ),
        action="looks_safe",
        tier_used=0,
        signals={"phone_risk": 0.18},
    )
