"""Rank sources by trust so stronger domains outvote weaker ones."""
import json
import os

CONFIG_PATH = os.path.join(os.path.dirname(__file__), "..", ".phase2", "sources.json")

# Base trust per domain. Adjust freely.
TRUST = {
    "cricbuzz.com": 0.95,
    "espncricinfo.com": 0.92,
    "icc-cricket.com": 0.90,
    "reuters.com": 0.95,
    "apnews.com": 0.94,
    "bbc.com": 0.93,
    "theguardian.com": 0.88,
    "thehindu.com": 0.85,
    "indianexpress.com": 0.82,
    "ndtv.com": 0.78,
    "aljazeera.com": 0.86,
    "bloomberg.com": 0.90,
    "ft.com": 0.90,
}
DEFAULT_TRUST = 0.60


def trust_of(domain):
    domain = (domain or "").lower().lstrip("www.")
    if domain in TRUST:
        return TRUST[domain]
    for known, score in TRUST.items():
        if domain.endswith(known):
            return score
    return DEFAULT_TRUST


def load_primary():
    try:
        with open(CONFIG_PATH, "r", encoding="utf-8") as f:
            cfg = json.load(f)
        return cfg.get("primary", {})
    except Exception:
        return {}


def score_source(domain, topic=""):
    base = trust_of(domain)
    primary = load_primary()
    for key, dom in primary.items():
        if key in (topic or "").lower() and (domain or "").lower().endswith(dom):
            return min(1.0, base + 0.05)
    return base


def rank_sources(domains, topic=""):
    return sorted(domains, key=lambda d: score_source(d, topic), reverse=True)
