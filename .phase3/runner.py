"""End-to-end Phase 3 runner: plan sources, fetch, verify, report."""
import json
import os
import sys
import urllib.request

HERE = os.path.dirname(__file__)
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", ".phase2"))

from scoring import rank_sources, score_source          # noqa: E402
from cache import get as cache_get, put as cache_put    # noqa: E402
from verifier import verify_claims, summarise           # noqa: E402

try:
    from multisource import load_config, build_query_plan  # noqa: E402
except Exception:
    load_config = None
    build_query_plan = None

HEADERS = {"User-Agent": "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36"}


def fetch(url, timeout=12):
    cached = cache_get(url)
    if cached is not None:
        return cached
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        body = r.read().decode("utf-8", errors="replace")
    cache_put(url, body)
    return body


def run(topic):
    if load_config is None:
        print("Phase 2 modules not found. Run phase2_patch.sh first.")
        return 1
    cfg = load_config()
    plan = build_query_plan(topic, cfg)
    ranked = rank_sources(plan, topic)
    print(f"Topic: {topic}")
    print(f"Sources planned: {len(ranked)} (top: {ranked[0]})")
    print("Ranking:")
    for d in ranked[:10]:
        print(f"  {score_source(d, topic):.2f}  {d}")

    claims = []
    for d in ranked[:3]:
        url = f"https://{d}"
        try:
            html = fetch(url)
            claims.append({"text": f"fetched {d}", "sources": [url]})
            print(f"  OK   {d} ({len(html)} bytes)")
        except Exception as e:
            print(f"  FAIL {d}: {e}")

    verified = verify_claims(claims)
    print("Verification:", summarise(verified))
    for c in verified:
        print(f"  [{c['status']}] {c['text']} -> {c['domains']}")
    return 0


if __name__ == "__main__":
    topic = " ".join(sys.argv[1:]) or "cricket score"
    sys.exit(run(topic))
