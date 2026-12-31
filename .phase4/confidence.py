"""Combine source trust, count and agreement into one score."""
import os
import sys

HERE = os.path.dirname(__file__)
sys.path.insert(0, os.path.join(HERE, "..", ".phase3"))

try:
    from scoring import score_source  # noqa: E402
except Exception:
    def score_source(domain, topic=""):
        return 0.6


def claim_confidence(claim, topic=""):
    domains = claim.get("domains") or []
    if not domains:
        return 0.0
    trusts = [score_source(d, topic) for d in domains]
    avg_trust = sum(trusts) / len(trusts)
    count_factor = min(1.0, len(domains) / 3.0)
    status_bonus = {
        "confirmed": 1.0,
        "single-source": 0.55,
        "unverified": 0.2,
    }.get(claim.get("status", "unverified"), 0.2)
    if claim.get("conflict"):
        status_bonus *= 0.5
    return round(0.5 * avg_trust + 0.3 * count_factor + 0.2 * status_bonus, 3)


def overall_confidence(claims, topic=""):
    if not claims:
        return 0.0
    scores = [claim_confidence(c, topic) for c in claims]
    return round(sum(scores) / len(scores), 3)


def grade(score):
    if score >= 0.8:
        return "high"
    if score >= 0.55:
        return "medium"
    if score >= 0.3:
        return "low"
    return "very low"
