"""Confirm every claim against at least two independent domains."""
from urllib.parse import urlparse


def domain_of(url):
    return urlparse(url or "").netloc.lower().lstrip("www.")


def verify_claims(claims, require_two=True):
    """
    claims: list of dicts {"text": str, "sources": [url, ...]}
    Returns list with added "status" field: confirmed / single-source / unverified.
    """
    out = []
    for c in claims:
        domains = {domain_of(u) for u in c.get("sources", []) if u}
        n = len(domains)
        if n >= 2:
            status = "confirmed"
        elif n == 1:
            status = "single-source" if require_two else "confirmed"
        else:
            status = "unverified"
        row = dict(c)
        row["domains"] = sorted(domains)
        row["status"] = status
        out.append(row)
    return out


def summarise(verified):
    counts = {"confirmed": 0, "single-source": 0, "unverified": 0}
    for c in verified:
        counts[c["status"]] = counts.get(c["status"], 0) + 1
    return counts
