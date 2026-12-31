"""Phase 4 end-to-end CLI."""
import json
import os
import sys
import urllib.request

HERE = os.path.dirname(__file__)
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", ".phase3"))
sys.path.insert(0, os.path.join(HERE, "..", ".phase2"))

from extract import extract, merge_claims            # noqa: E402
from contradict import detect, conflicts_for         # noqa: E402
from confidence import claim_confidence, overall_confidence, grade  # noqa: E402
from report import as_text, as_json                  # noqa: E402
from cache import get as cache_get, put as cache_put # noqa: E402
from scoring import rank_sources                     # noqa: E402
from verifier import verify_claims, summarise        # noqa: E402

try:
    from multisource import load_config, build_query_plan  # noqa: E402
except Exception:
    load_config = None
    build_query_plan = None

HEADERS = {"User-Agent": "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36"}


def fetch(url, timeout=15):
    cached = cache_get(url)
    if cached is not None:
        return cached
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        body = r.read().decode("utf-8", errors="replace")
    cache_put(url, body)
    return body


def run(topic, as_json_out=False, max_sources=10):
    if load_config is None:
        print("Phase 2 modules not found. Run phase2_patch.sh first.")
        return 1
    cfg = load_config()
    plan = build_query_plan(topic, cfg)
    ranked = rank_sources(plan, topic)[:max_sources]

    per_source = []
    for d in ranked:
        url = f"https://{d}"
        try:
            html = fetch(url)
            claims = extract(html, url)
            per_source.append(claims)
            print(f"  OK   {d} ({len(claims)} claims)", file=sys.stderr)
        except Exception as e:
            print(f"  FAIL {d}: {e}", file=sys.stderr)

    merged = merge_claims(per_source)
    verified = verify_claims(merged)
    conflicts = detect(verified)

    for c in verified:
        cf = conflicts_for(c, conflicts)
        c["conflict"] = cf is not None
        c["confidence"] = claim_confidence(c, topic)

    overall = overall_confidence(verified, topic)
    g = grade(overall)

    if as_json_out:
        print(as_json(topic, verified, conflicts, overall, g))
    else:
        print(as_text(topic, verified, conflicts, overall, g))
    return 0


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if a != "--json"]
    want_json = "--json" in sys.argv[1:]
    topic = " ".join(args) or "cricket score"
    sys.exit(run(topic, as_json_out=want_json))
