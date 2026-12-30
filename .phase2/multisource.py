"""Multi-source search fan-out with primary-source preference and fact cross-check."""
import json
import os
from urllib.parse import urlparse

CONFIG_PATH = os.path.join(os.path.dirname(__file__), "sources.json")


def load_config():
    with open(CONFIG_PATH, "r", encoding="utf-8") as f:
        return json.load(f)


def pick_sources(topic, config):
    topic = (topic or "").lower()
    sports = config.get("sports", {})
    for key, sites in sports.items():
        if key in topic:
            primary = config.get("primary", {}).get(key)
            if primary and primary in sites:
                sites = [primary] + [s for s in sites if s != primary]
            return sites
    return sports.get("general", [])


def dedupe_results(results):
    seen = set()
    out = []
    for r in results:
        domain = urlparse(r.get("url", "")).netloc.lower()
        if not domain or domain in seen:
            continue
        seen.add(domain)
        out.append(r)
    return out


def cross_check(claims):
    """claims: list of dicts {text, sources:[domain,...]}. Flags single-source claims."""
    return [c for c in claims if len(set(c.get("sources", []))) < 2]


def build_query_plan(topic, config):
    sites = pick_sources(topic, config)
    minimum = config.get("min_sources_per_query", 10)
    if len(sites) < minimum:
        sites = sites + [s for s in config["sports"]["general"] if s not in sites]
    return sites[:max(minimum, len(sites))]


if __name__ == "__main__":
    cfg = load_config()
    plan = build_query_plan("cricket score", cfg)
    print("Primary cricket source:", plan[0])
    print("Total sources:", len(plan))
    for s in plan:
        print(" -", s)
