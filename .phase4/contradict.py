"""Flag claims whose numbers disagree across independent sources."""
import re
from urllib.parse import urlparse

NUM = re.compile(r"\b\d+(?:[.,]\d+)?\b")


def domain_of(url):
    return urlparse(url or "").netloc.lower().lstrip("www.")


def numbers_in(text):
    return [float(n.replace(",", "")) for n in NUM.findall(text or "")]


def topic_key(text):
    """A rough key: first 4 significant words, lowercased."""
    words = [w.lower() for w in re.findall(r"[A-Za-z]{3,}", text or "")]
    return " ".join(words[:4])


def detect(claims):
    """
    claims: list of {"text", "sources", "domains"}.
    Returns list of conflict groups: {"key", "variants": [{text, domains, numbers}]}.
    """
    buckets = {}
    for c in claims:
        k = topic_key(c["text"])
        if not k:
            continue
        buckets.setdefault(k, []).append(c)

    conflicts = []
    for k, group in buckets.items():
        if len(group) < 2:
            continue
        variants = []
        for c in group:
            nums = numbers_in(c["text"])
            doms = c.get("domains") or [domain_of(u) for u in c.get("sources", [])]
            variants.append({"text": c["text"], "domains": doms, "numbers": nums})
        # Conflict if the same topic has different number sets.
        sets = {tuple(sorted(v["numbers"])) for v in variants}
        if len(sets) > 1:
            conflicts.append({"key": k, "variants": variants})
    return conflicts


def conflicts_for(claim, conflicts):
    k = topic_key(claim["text"])
    for c in conflicts:
        if c["key"] == k:
            return c
    return None
