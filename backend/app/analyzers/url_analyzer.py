"""Link analyzer: is this URL pretending to be a Kazakh bank / government / shop?

Combines fast offline features + optional live intelligence (SSRF-safe, 2.5s timeout):
  - Look-alike brand names (kaspi-bonus.kz, ka5pi.kz)
  - Hidden letters (punycode / Cyrillic homoglyphs)
  - Short-link redirect expansion (bit.ly / clck.ru -> inspects the REAL destination domain!)
  - Live RDAP domain-age lookup (brand-new domains registered < 30 days ago are high-risk!)
"""
import ipaddress
import re
import socket
from datetime import datetime, timezone
from difflib import SequenceMatcher
from functools import lru_cache
from urllib.parse import urlparse

import httpx

from app.schemas import LinkReport

OFFICIAL_DOMAINS = {
    "kaspi.kz", "halykbank.kz", "homebank.kz", "egov.kz", "gov.kz", "enpf.kz",
    "olx.kz", "krisha.kz", "kolesa.kz", "kazpost.kz", "post.kz", "kcell.kz", "activ.kz",
    "beeline.kz", "tele2.kz", "altel.kz", "telecom.kz", "freedombank.kz", "ffin.kz",
    "bcc.kz", "jusan.kz", "forte.kz", "fortebank.com", "berekebank.kz", "nationalbank.kz",
    "technodom.kz", "magnum.kz", "wildberries.kz", "wildberries.ru", "airastana.com",
    "flyarystan.com", "railways.kz", "bilet.railways.kz", "google.com", "youtube.com",
    "whatsapp.com", "telegram.org", "t.me", "instagram.com",
}

BRANDS = [
    "kaspi", "halyk", "homebank", "egov", "enpf", "olx", "krisha", "kolesa", "kazpost",
    "kcell", "activ", "beeline", "tele2", "freedom", "jusan", "forte", "bereke",
    "nationalbank", "nacbank", "telegram", "whatsapp", "magnum", "wildberries",
]

AMBIGUOUS_BRANDS = {"activ", "forte", "olx", "bereke", "freedom", "magnum"}

SHORTENERS = {
    "bit.ly", "tinyurl.com", "clck.ru", "goo.su", "cutt.ly", "t.ly", "is.gd",
    "u.to", "vk.cc", "rb.gy", "shorturl.at", "tiny.cc",
}
RISKY_TLDS = {
    "top", "xyz", "icu", "online", "site", "click", "shop", "live", "buzz",
    "monster", "rest", "sbs", "cfd", "store", "fun", "space", "website", "info", "pw",
}
FREE_HOSTING = (
    "ngrok", "vercel.app", "netlify.app", "github.io", "firebaseapp.com", "web.app",
    "pages.dev", "glitch.me", "000webhost", "tilda.ws", "wixsite.com", "blogspot.",
)
PHISHING_WORDS = [
    "bonus", "priz", "prize", "gift", "verify", "secure", "login", "vyplata",
    "kompens", "golos", "vote", "konkurs", "dostavka", "delivery", "oplata",
    "payment", "cashback", "invest", "tolem", "dauys", "akcia", "akciya",
]
TWO_LEVEL_SUFFIXES = {"com.kz", "org.kz", "gov.kz", "edu.kz", "net.kz", "co.uk", "com.ru", "org.ru"}

_LEET = str.maketrans({"0": "o", "1": "l", "3": "e", "4": "a", "5": "s", "7": "t", "8": "b"})


def registrable_domain(host: str) -> str:
    parts = host.split(".")
    if len(parts) >= 3 and ".".join(parts[-2:]) in TWO_LEVEL_SUFFIXES:
        return ".".join(parts[-3:])
    return ".".join(parts[-2:])


def _is_official(host: str) -> bool:
    return any(host == d or host.endswith("." + d) for d in OFFICIAL_DOMAINS)


def is_public_host(host: str) -> bool:
    """SSRF protection: never let live network checks contact localhost or private LAN IPs."""
    if not host or host in {"localhost", "localhost.localdomain"}:
        return False
    try:
        ip = ipaddress.ip_address(host)
        return not (ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_reserved)
    except ValueError:
        pass
    try:
        infos = socket.getaddrinfo(host, None, proto=socket.IPPROTO_TCP)
        for info in infos:
            ip = ipaddress.ip_address(info[4][0])
            if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_reserved:
                return False
        return bool(infos)
    except OSError:
        return False


def _expand_shortener(url: str) -> str | None:
    """Follow redirects safely (max 4 hops, 2.5s timeout, SSRF-checked) to reveal the real target."""
    current = url if "://" in url else "https://" + url
    try:
        with httpx.Client(timeout=2.5, follow_redirects=False) as client:
            for _ in range(4):
                parsed = urlparse(current)
                if parsed.scheme not in {"http", "https"} or not is_public_host(parsed.hostname or ""):
                    return None
                resp = client.head(current, headers={"User-Agent": "PauseSafetyCheck/1.0"})
                if resp.status_code in {301, 302, 303, 307, 308} and resp.headers.get("location"):
                    loc = resp.headers["location"]
                    current = str(resp.url.join(loc))
                else:
                    break
        return current
    except Exception:
        return None


@lru_cache(maxsize=256)
def _lookup_domain_age_days(reg_domain: str) -> int | None:
    """Query public RDAP to see how many days ago this domain was registered."""
    try:
        resp = httpx.get(
            f"https://rdap.org/domain/{reg_domain}",
            timeout=2.5,
            follow_redirects=True,
            headers={"User-Agent": "PauseSafetyCheck/1.0"},
        )
        if resp.status_code != 200:
            return None
        data = resp.json()
        for ev in data.get("events", []):
            if ev.get("eventAction") == "registration" and ev.get("eventDate"):
                raw_dt = ev["eventDate"].replace("Z", "+00:00")
                created = datetime.fromisoformat(raw_dt)
                if created.tzinfo is None:
                    created = created.replace(tzinfo=timezone.utc)
                return max(0, (datetime.now(timezone.utc) - created).days)
    except Exception:
        return None
    return None


def analyze(url: str, live: bool = False) -> LinkReport:
    raw = url.strip()
    parsed = urlparse(raw if "://" in raw else "http://" + raw)
    host = (parsed.hostname or "").lower().rstrip(".")
    reasons: list[str] = []
    risks: list[float] = []
    resolved_url: str | None = None
    domain_age: int | None = None

    def add(risk: float, reason: str) -> None:
        risks.append(risk)
        reasons.append(reason)

    if not host:
        return LinkReport(url=raw, domain="", score=0.5, reasons=["Cannot read the address"])

    reg = registrable_domain(host)

    # Live short-link expansion: follow bit.ly / clck.ru to inspect the real destination!
    if live and reg in SHORTENERS:
        expanded = _expand_shortener(raw)
        if expanded and expanded != raw:
            resolved_url = expanded
            exp_parsed = urlparse(expanded)
            exp_host = (exp_parsed.hostname or "").lower().rstrip(".")
            if exp_host and exp_host != host:
                add(0.25, f"Short link redirects to '{exp_host}'")
                host = exp_host
                parsed = exp_parsed
                reg = registrable_domain(host)

    if _is_official(host):
        return LinkReport(
            url=raw,
            domain=host,
            score=0.02,
            reasons=["Official domain"],
            official=True,
            resolved_url=resolved_url,
        )

    try:
        ipaddress.ip_address(host)
        add(0.5, "Uses a raw IP address instead of a name")
    except ValueError:
        pass

    if "xn--" in host:
        add(0.5, "Punycode: hidden look-alike letters in the address")
    if re.search(r"[^\x00-\x7f]", host):
        add(0.5, "Non-Latin letters in the address (look-alike trick)")

    label = reg.split(".")[0]
    tld = host.rsplit(".", 1)[-1]
    normalized = host.translate(_LEET)

    tokens = re.split(r"[.-]", normalized)
    brand_hit = next(
        (b for b in BRANDS if (b in tokens) or (b not in AMBIGUOUS_BRANDS and b in normalized)),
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

    # Live RDAP domain-age lookup (catch brand-new scam domains registered days ago)
    if live and "." in reg and not reg.endswith(".local"):
        domain_age = _lookup_domain_age_days(reg)
        if domain_age is not None:
            if domain_age < 30:
                add(0.45, f"Brand-new domain registered only {domain_age} day(s) ago")
            elif domain_age < 90:
                add(0.20, f"Very young domain registered {domain_age} days ago")

    keep = 1.0
    for r in risks:
        keep *= 1 - r
    score = 1 - keep if risks else 0.1
    if not risks:
        reasons.append("No red flags found, but the site is unknown")
    return LinkReport(
        url=raw,
        domain=host,
        score=round(score, 4),
        reasons=reasons,
        resolved_url=resolved_url,
        domain_age_days=domain_age,
    )
