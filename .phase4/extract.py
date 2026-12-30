"""Pull candidate claims out of fetched HTML."""
import re

STRIP_TAGS = re.compile(r"<[^>]+>")
WS = re.compile(r"\s+")
SENT_SPLIT = re.compile(r"(?<=[.!?])\s+(?=[A-Z0-9])")

# A claim must contain a digit, a score pattern, or a strong fact verb.
NUM_RE = re.compile(r"\b\d+(?:[.,]\d+)?\b")
SCORE_RE = re.compile(r"\b\d+\s*[-/]\s*\d+\b")
FACT_VERBS = re.compile(
    r"\b(beat|won|defeated|lead|leads|trail|trails|scored|score|"
    r"announced|reported|confirmed|signed|launched|resigned|"
    r"elected|appointed|arrested|died|killed|injured)\b",
    re.IGNORECASE,
)


def to_text(html):
    text = STRIP_TAGS.sub(" ", html or "")
    return WS.sub(" ", text).strip()


def sentences(text):
    return [s.strip() for s in SENT_SPLIT.split(text) if s.strip()]


def looks_like_claim(s):
    if len(s) < 20 or len(s) > 300:
        return False
    if SCORE_RE.search(s):
        return True
    if NUM_RE.search(s) and FACT_VERBS.search(s):
        return True
    if FACT_VERBS.search(s) and len(s) > 40:
        return True
    return False


def extract(html, url, max_claims=40):
    text = to_text(html)
    out = []
    seen = set()
    for s in sentences(text):
        if not looks_like_claim(s):
            continue
        key = s.lower()
        if key in seen:
            continue
        seen.add(key)
        out.append({"text": s, "sources": [url]})
        if len(out) >= max_claims:
            break
    return out


def merge_claims(per_source):
    """per_source: list of lists of claim dicts -> deduped list with merged sources."""
    keyed = {}
    for claims in per_source:
        for c in claims:
            k = c["text"].lower()
            if k not in keyed:
                keyed[k] = {"text": c["text"], "sources": list(c["sources"])}
            else:
                for u in c["sources"]:
                    if u not in keyed[k]["sources"]:
                        keyed[k]["sources"].append(u)
    return list(keyed.values())
