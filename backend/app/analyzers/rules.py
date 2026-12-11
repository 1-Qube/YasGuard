"""Tier 0: hand-written rules (Russian + Kazakh).

Each rule detects one manipulation TACTIC that scammers use. Rules are instant, work offline,
and are easy to explain to judges: "we found the phrase 'продиктуйте код' -> OTP request".
"""
import re
from dataclasses import dataclass, field

from app.schemas import ScamType, Tactic

# How suspicious each tactic is on its own (0..1). Combined with "noisy-OR" below.
TACTIC_WEIGHTS: dict[Tactic, float] = {
    Tactic.otp_request: 0.65,
    Tactic.remote_access: 0.65,
    Tactic.personal_data_request: 0.48,
    Tactic.secrecy: 0.42,
    Tactic.payment_request: 0.38,
    Tactic.authority: 0.30,
    Tactic.too_good_to_be_true: 0.32,
    Tactic.emotional_pressure: 0.35,
    Tactic.urgency: 0.25,
}

# Regex patterns (lower-case). Stems like "переве" match "переведите", "перевести", ...
TACTIC_PATTERNS: dict[Tactic, list[str]] = {
    Tactic.otp_request: [
        r"(продиктуй|назови|сообщи|скажи|отправь|перешли|скинь)\w*\s+(\w+\s+){0,3}код",
        r"(назовите|продиктуйте|сообщите|отправьте)\s+(\w+\s+){0,2}\d-?значн\w*\s+код",
        r"код\w*\s+(из|с)\s+(смс|sms|сообщени)",
        r"cvv|cvc|тр(и|ёх|ех) цифр\w* на оборот",
        r"кодты\s+(\w+\s+){0,3}(айт|жібер|бер)",
        r"(?:келген|sms|смс)\s+кодты\s+(\w+\s+){0,2}(айт|жібер|бер)",
        r"артындағы\s+үш\s+сан",
        r"(send|tell|give|read|share|text|say|dictate|confirm)\s+(me\s+)?(the\s+|your\s+|a\s+|that\s+)?(\d-?digit\s+)?(sms\s+|verification\s+|security\s+|one-?time\s+|otp\s+|confirmation\s+)?code",
        r"(need|want)\s+(you\s+)?to\s+(say|tell|give|read|send)\s+(me\s+)?(the\s+|your\s+|a\s+)?(\d-?digit\s+)?(sms\s+|verification\s+|security\s+|otp\s+)?code",
        r"(three|3)\s+digits\s+on\s+the\s+back",
    ],
    Tactic.remote_access: [
        r"anydesk|any desk|rustdesk|teamviewer|энидеск|эни деск",
        r"демонстрац\w+ экрана|экранды көрсет|share\s+your\s+screen|remote\s+access",
        r"(установите|скачайте|орнатыңыз)\s+(\w+\s+){0,2}(приложени|қосымша)\w*\s+(\w+\s+){0,2}(для защиты|по ссылке|қорғау)",
    ],
    Tactic.personal_data_request: [
        r"(сообщите|назовите|введите|скиньте|пришлите)\s+(\w+\s+){0,2}(номер\w*\s+карт|данные карт|иин|паспорт|удостоверени|срок\w*\s+действия)",
        r"данные\s+карт\w*\s*(и|,|енгізіңіз)",
        r"пин-?код|пароль от\s+(?!wi-?fi|вай-?фай)(каспи|kaspi|halyk|халык|egov|банка|кабинет|аккаунт|почт)",
        r"карта\s+(нөмір|деректер)\w*\s+(\w+\s+){0,2}(енгіз|айт|жібер|бер)",
        r"(жсн|жеке куәлік)\w*\s+(\w+\s+){0,2}(айт|жібер|бер|раста)",
        r"введите данные\s+(карт|паспорт|иин|удостоверен)",
        r"(send|give|tell|share|enter|confirm)\s+(me\s+)?(your\s+)?(bank\s+|credit\s+|debit\s+)?(card\s*(number|details|cvv|cvc|pin|info)?|pin\s*code|password|passport|id\s+number)",
    ],
    Tactic.secrecy: [
        r"никому не (говори|рассказыв)",
        r"не (говори|сообщай)\w*\s+(\w+\s+){0,2}(родствен|мам|пап|сын|дочер|детям|жене|мужу)",
        r"тайн\w* следстви",
        r"не кладите трубку",
        r"(?<!кодты\s)(?<!оны\s)ешкімге\s+айтпа",
        r"(әкеме|анама|балаларыңызға|туыстарыңызға)\s+айтпа",
        r"трубканы қоймаңыз|тұтқаны қоймаңыз",
        r"keep\s+this\s+(call\s+)?secret|don'?t\s+tell\s+(anyone|your\s+family)|do\s+not\s+hang\s+up",
    ],
    Tactic.payment_request: [
        r"(безопасн|резервн|защищённ|защищенн|временн)\w*\s+сч[её]т",
        r"қауіпсіз\s+шот|резервтік\s+шот|safe\s+account",
        r"(переведи|переведите|перевести|скинь|скиньте|отправь|отправьте)\s+(\w+\s+){0,4}(деньг|сумм|\d|на\s+(эту|мою|указанн\w+|другую)\s+(карт|сч[её]т)|на\s+сч[её]т\s+нацбанк)",
        r"(оплатите|внесите)\s+(\w+\s+){0,2}(налог|комисси|штраф|предоплат|доставк|хранени|пошлин|услуг)",
        r"(?<!назар\s)аударыңыз(шы)?|ақша\s+(жібер|аудар|бер|керек)",
        r"(салық|комиссия|жеткізуді|айыппұл)\s+төлеңіз",
        r"передать\s+деньги|курьер\w*\s+(подъедет|приедет)\s+к\s+дому",
        r"(оформите|возьмите)\s+(\w+\s+){0,2}(встречн\w+\s+)?кредит",
        r"(transfer|send|wire|pay)\s+(\w+\s+){0,3}(money|funds|savings|tax|fee|gift\s+card|\$\d|\d+\s*(usd|kzt|tenge))",
    ],
    Tactic.authority: [
        r"служб\w* безопасности|отдел\w* безопасности|сотрудник\w* банка",
        r"национальн\w* банк|нацбанк",
        r"полици|киберпол|следовател|прокуратур|кнб|комитет\w* национальной",
        r"финансов\w+ мониторинг|афм",
        r"қауіпсіздік қызмет|ұлттық банк|тергеуші|ұқк",
        r"поддержка\s+(whatsapp|telegram|kaspi|halyk)",
        r"(я|мы|звоню|звоним|беспоко\w+)\s+(вам\s+)?из\s+(каспи|kaspi|халык|halyk|форте|forte|банка|egov|егов|полици|нацбанк)",
        r"мен\s+(каспи|kaspi|халық|halyk|банк|полиция|egov)\w*\s+(\w+\s+){0,2}(хабарлас|қоңырау|қызметкер)",
        r"(i\s+am|i'?m|calling|this\s+is)\s+(calling\s+)?(you\s+)?from\s+(the\s+)?(kaspi|halyk|forte|jusan|bereke|egov|bank|police|national\s+bank|security)",
        r"bank\s+security|fraud\s+department|national\s+bank|police\s+(officer|investigator)|tax\s+office",
    ],
    Tactic.urgency: [
        r"срочно|немедленно|прямо сейчас",
        r"в течение\s+(\d+\s*(минут|мин|час)|часа|суток)",
        r"через\s+\d+\s*(час|мин)",
        r"будет\s+(заблокир|отключ|удал|заморож|приостановл|списан)",
        r"последний день|осталось\s+\d+\s*(час|мин|мест)",
        r"шұғыл|тез арада|дереу|бұғатталады|бұғатталды",
        r"urgently|immediately|right\s+now|account\s+(has\s+been\s+|will\s+be\s+)?(locked|blocked|suspended|frozen)",
    ],
    Tactic.too_good_to_be_true: [
        r"выиграл\w*|победител\w*\s+(акци|розыгрыш)|приз\s+\d|розыгрыш",
        r"(положена|начислен\w*)\s+(\w+\s+){0,2}(компенсац|выплат|кэшб)",
        r"единовременн\w+\s+выплат",
        r"пассивн\w+\s+доход|гарантированн\w+\s+доход|без риска|\d+\s?%\s+в\s+месяц|л[её]гкий\s+заработок",
        r"ұтып алдыңыз|жүлде\w*|біржолғы төлем|өтемақы\s+есептелд",
        r"дарит\s+сертификат|сертификат на \d",
        r"карт\w*\s+(в аренду|для при[её]ма перевод)",
        r"you\s+(have\s+)?won\s+a|guaranteed\s+(profit|income|return)|risk-?free\s+invest",
    ],
    Tactic.emotional_pressure: [
        r"попал\w* в (аварию|дтп|беду|больниц)|сбил\w* человека|задержал\w* полиц",
        r"(мама|папа|бабушка|дедушка|бабуль|апа|әже)\W+(\w+\W+){0,4}(помоги|срочно|апатқа|авария|көмектес)",
        r"после дтп|срочная операция",
        r"апатқа түстім|авария болды|полиция ұстап алды|ауруханада.*ота|ота жасау керек",
        r"(у меня |пишу с )?(новый номер|номера друга|досымның нөмір|досымның номер|жаңа нөмір)",
        r"(had\s+an\s+accident|arrested\s+by\s+police|in\s+the\s+hospital).*(money|help|send)|this\s+is\s+my\s+new\s+number",
    ],
}

# Phrases from REAL bank OTP messages or anti-scam public warnings. They lower the rule score.
SAFETY_PATTERNS = [
    r"никому не (сообщайте|говорите)\s+(этот\s+)?код",
    r"не сообщайте (его|код)\s+никому",
    r"никому не сообщайте",
    r"не диктуйте\s+(смс|sms)-?код",
    r"кодты ешкімге",
    r"оны ешкімге айтпаңыз",
    r"ешқашан\s+(?:[a-zа-яёәіңғүұқөһ]+\s+){0,2}код\w*\s+(сұрамайды|айтпаңыз)",
    r"никогда не (просит|запрашивает|требует)",
    r"(полиция|нацбанк\s+рк|банк)\s+(напоминает|предупреждает|ескертеді)",
    r"never\s+(share|tell|give)\s+(this\s+)?(code|otp|pin|password)",
    r"do\s+not\s+share\s+(this\s+)?(code|otp)",
]

URL_PATTERN = re.compile(
    r"(?:https?://)?(?:[a-z0-9-]+\.)+[a-z]{2,}(?:/[^\s,;«»\"')]*)?", re.IGNORECASE
)

_COMPILED = {t: [re.compile(p, re.IGNORECASE) for p in ps] for t, ps in TACTIC_PATTERNS.items()}
_SAFETY = [re.compile(p, re.IGNORECASE) for p in SAFETY_PATTERNS]


@dataclass
class RuleResult:
    score: float
    tactics: list[Tactic] = field(default_factory=list)
    evidence: list[str] = field(default_factory=list)
    urls: list[str] = field(default_factory=list)
    type_hint: ScamType = ScamType.none
    safety_phrase: bool = False


def _guess_type(tactics: set[Tactic], text: str) -> ScamType:
    """Rough scam-type guess from rules; the ML model refines this."""
    t = text.lower()
    if Tactic.remote_access in tactics:
        return ScamType.remote_access
    if re.search(r"проголос|голосован|дауыс бер|случайно отправил|қателесіп", t):
        return ScamType.account_takeover
    if Tactic.emotional_pressure in tactics:
        return ScamType.relative_in_trouble
    if re.search(r"пенси|енпф|выплат|egov|зейнет|төлем|өтемақы|компенсац", t):
        return ScamType.social_payment
    if re.search(r"сим-?карт|sim|абонент|kcell|beeline|tele2|актив|activ", t):
        return ScamType.operator_sim
    if re.search(r"посылк|доставк|olx|kazpost|krisha|wildberries|сәлемдеме|жеткізу", t):
        return ScamType.marketplace_delivery
    if re.search(r"инвест|крипт|пассивн\w+ доход|акции|300%", t):
        return ScamType.investment
    if re.search(r"выиграл|приз|розыгрыш|ұтып|жүлде|сертификат", t):
        return ScamType.prize_lottery
    if re.search(r"аренду|при[её]ма перевод|жұмыс.*карта|картаңыз керек|дроппер", t):
        return ScamType.job_dropper
    if Tactic.authority in tactics and re.search(r"полиц|кнб|прокур|следов|тергеуш|ұқк|афм", t):
        return ScamType.fake_authority
    if Tactic.authority in tactics or Tactic.otp_request in tactics:
        return ScamType.fake_bank_security
    return ScamType.other if tactics else ScamType.none


def analyze(text: str) -> RuleResult:
    tactics: list[Tactic] = []
    evidence: list[str] = []
    for tactic, patterns in _COMPILED.items():
        for p in patterns:
            m = p.search(text)
            if m:
                tactics.append(tactic)
                evidence.append(m.group(0).strip())
                break

    # noisy-OR: P(scam) = 1 - product(1 - weight) over detected tactics
    keep = 1.0
    for t in tactics:
        keep *= 1 - TACTIC_WEIGHTS[t]
    score = 1 - keep

    safety = any(p.search(text) for p in _SAFETY)
    if safety and Tactic.remote_access not in tactics:
        # Real bank OTP message or anti-scam awareness PSA -> not a scam.
        score *= 0.15

    urls = [u.rstrip(".") for u in URL_PATTERN.findall(text)]
    return RuleResult(
        score=round(score, 4),
        tactics=tactics,
        evidence=evidence,
        urls=urls,
        type_hint=_guess_type(set(tactics), text) if score >= 0.3 else ScamType.none,
        safety_phrase=safety,
    )
