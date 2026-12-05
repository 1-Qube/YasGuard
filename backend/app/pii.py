"""Personal-data redactor.

Before ANY text is sent to the cloud LLM, we mask card numbers, IIN (Kazakh ID numbers),
phone numbers, emails and SMS codes. Responsible AI: the cloud never sees the user's real data.
(Money amounts are kept, because they help the AI understand the scam.)
"""
import re

_PATTERNS: list[tuple[re.Pattern, str]] = [
    (re.compile(r"\b(?:\d[ -]?){15}\d\b"), "[CARD]"),            # 16-digit card number
    (re.compile(r"\b\d{12}\b"), "[IIN]"),                          # 12-digit IIN
    (re.compile(r"(?:\+7|\b8)[\s(-]*\d{3}[\s)-]*\d{3}[\s-]*\d{2}[\s-]*\d{2}\b"), "[PHONE]"),
    (re.compile(r"[\w.+-]+@[\w-]+\.[\w.]+"), "[EMAIL]"),
]

# SMS / OTP codes: 4-6 digits that come right after a word like "код", "code", "коды".
_CODE = re.compile(r"(?i)(код\w*|code|пароль|құпия сөз)(\D{0,15}?)(\d{4,6})\b")


def redact(text: str) -> str:
    for pattern, token in _PATTERNS:
        text = pattern.sub(token, text)
    return _CODE.sub(lambda m: f"{m.group(1)}{m.group(2)}[CODE]", text)
