"""Link analyzer: is this URL pretending to be a Kazakh bank / government / shop?

Uses explainable features (each adds risk and a human-readable reason):
lookalike brand names (kaspi-bonus.kz, ka5pi.kz), hidden letters (punycode / Cyrillic),
short links, risky domain zones, free hosting, IP addresses, phishing keywords.
"""
import ipaddress
import re
from difflib import SequenceMatcher
from urllib.parse import urlparse

from app.schemas import LinkReport

# Real domains of popular Kazakh services (and their subdomains) are trusted.
OFFICIAL_DOMAINS = {
    "kaspi.kz", "halykbank.kz", "homebank.kz", "egov.kz", "gov.kz", "enpf.kz",
    "olx.kz", "krisha.kz", "kolesa.kz", "kazpost.kz", "post.kz", "kcell.kz", "activ.kz",
    "beeline.kz", "tele2.kz", "altel.kz", "telecom.kz", "freedombank.kz", "ffin.kz",
    "bcc.kz", "jusan.kz", "forte.kz", "fortebank.com", "berekebank.kz", "nationalbank.kz",
    "technodom.kz", "magnum.kz", "wildberries.kz", "wildberries.ru", "airastana.com",
    "flyarystan.com", "railways.kz", "bilet.railways.kz", "google.com", "youtube.com",
    "whatsapp.com", "telegram.org", "t.me", "instagram.com",
}

# Brand words scammers put into fake domains.
BRANDS = [
    "kaspi", "halyk", "homebank", "egov", "enpf", "olx", "krisha", "kolesa", "kazpost",
    "kcell", "activ", "beeline", "tele2", "freedom", "jusan", "forte", "bereke",
    "nationalbank", "nacbank", "telegram", "whatsapp", "magnum", "wildberries",
]

# Short/common words: only count them when they are a whole part of the address (olx-pay.top),
# so that e.g. "productivity.com" is not flagged because it contains "activ".
AMBIGUOUS_BRANDS = {"activ", "forte", "olx", "bereke", "freedom", "magnum"}

SHORTENERS = {"bit.ly", "tinyurl.com", "clck.ru", "goo.su", "cutt.ly", "t.ly", "is.gd",
              "u.to", "vk.cc", "rb.gy", "shorturl.at", "tiny.cc"}
RISKY_TLDS = {"top", "xyz", "icu", "online", "site", "click", "shop", "live", "buzz",
              "monster", "rest", "sbs", "cfd", "store", "fun", "space", "website", "info", "pw"}
FREE_HOSTING = ("ngrok", "vercel.app", "netlify.app", "github.io", "firebaseapp.com", "web.app",
                "pages.dev", "glitch.me", "000webhost", "tilda.ws", "wixsite.com", "blogspot.")
PHISHING_WORDS = ["bonus", "priz", "prize", "gift", "verify", "secure", "login", "vyplata",
                  "kompens", "golos", "vote", "konkurs", "dostavka", "delivery", "oplata",
                  "payment", "cashback", "invest", "tolem", "dauys", "akcia", "akciya"]
TWO_LEVEL_SUFFIXES = {"com.kz", "org.kz", "gov.kz", "edu.kz", "net.kz", "co.uk", "com.ru", "org.ru"}

# Digits that scammers use instead of letters: ka5pi -> kaspi
_LEET = str.maketrans({"0": "o", "1": "l", "3": "e", "4": "a", "5": "s", "7": "t", "8": "b"})


def registrable_domain(host: str) -> str:
    parts = host.split(".")
    if len(parts) >= 3 and ".".join(parts[-2:]) in TWO_LEVEL_SUFFIXES:
        return ".".join(parts[-3:])
    return ".".join(parts[-2:])


def _is_official(host: str) -> bool:
    return any(host == d or host.endswith("." + d) for d in OFFICIAL_DOMAINS)


def analyze(url: str) -> LinkReport:
    raw = url.strip()
    parsed = urlparse(raw if "://" in raw else "http://" + raw)
    host = (parsed.hostname or "").lower().rstrip(".")
    reasons: list[str] = []
    risks: list[float] = []

    def add(risk: float, reason: str) -> None:
        risks.append(risk)
        reasons.append(reason)

    if not host:
        return LinkReport(url=raw, domain="", score=0.5, reasons=["Cannot read the address"])

    if _is_official(host):
        return LinkReport(url=raw, domain=host, score=0.02, reasons=["Official domain"], official=True)

    try:
        ipaddress.ip_address(host)
        add(0.5, "Uses a raw IP address instead of a name")
    except ValueError:
        pass

    if "xn--" in host:
        add(0.5, "Punycode: hidden look-alike letters in the address")
    if re.search(r"[^\x00-\x7f]", host):
        add(0.5, "Non-Latin letters in the address (look-alike trick)")

    reg = registrable_domain(host)
    label = reg.split(".")[0]
    tld = host.rsplit(".", 1)[-1]
    normalized = host.translate(_LEET)

    tokens = re.split(r"[.-]", normalized)
    brand_hit = next(
        (b for b in BRANDS
         if (b in tokens) or (b not in AMBIGUOUS_BRANDS and b in normalized)),
        None,
    )
    if brand_hit:
        add(0.6, f"Uses the name '{brand_hit}' but is NOT the official site")
    else:
        for b in BRANDS:
            ratio = SequenceMatcher(None, label.translate(_LEET), b).ratio()
            if ratio >= 0.8:
                add(0.6, f"Looks very similar to '{b}' (look-alike domain)")
                break

    if reg in SHORTENERS:
        add(0.35, "Short link hides the real destination")
    if tld in RISKY_TLDS:
        add(0.3, f"Domain zone '.{tld}' is often used by scammers")
    if any(h in host for h in FREE_HOSTING):
        add(0.25, "Hosted on a free website builder")
    if host.count("-") >= 2:
        add(0.15, "Many hyphens in the address")
    if len(host) > 30:
        add(0.1, "Unusually long address")
    if "@" in raw:
        add(0.4, "Contains '@' which hides the real address")
    if parsed.scheme == "http" and "://" in raw:
        add(0.1, "Not encrypted (http, not https)")
    path_and_host = (host + parsed.path).lower()
    word = next((w for w in PHISHING_WORDS if w in path_and_host), None)
    if word:
        add(0.2, f"Phishing keyword '{word}' in the link")

    keep = 1.0
    for r in risks:
        keep *= 1 - r
    score = 1 - keep if risks else 0.1  # unknown site with no red flags: slightly uncertain
    if not risks:
        reasons.append("No red flags found, but the site is unknown")
    return LinkReport(url=raw, domain=host, score=round(score, 4), reasons=reasons)
