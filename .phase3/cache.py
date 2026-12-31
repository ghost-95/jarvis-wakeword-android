"""Simple file-based TTL cache for fetched pages."""
import hashlib
import json
import os
import time

CACHE_DIR = os.path.join(os.path.dirname(__file__), "cache")
DEFAULT_TTL = 600  # 10 minutes


def _key(url):
    return hashlib.sha256(url.encode("utf-8")).hexdigest()[:32]


def _path(url):
    os.makedirs(CACHE_DIR, exist_ok=True)
    return os.path.join(CACHE_DIR, _key(url) + ".json")


def get(url, ttl=DEFAULT_TTL):
    p = _path(url)
    if not os.path.exists(p):
        return None
    try:
        with open(p, "r", encoding="utf-8") as f:
            entry = json.load(f)
    except Exception:
        return None
    if time.time() - entry.get("ts", 0) > ttl:
        return None
    return entry.get("body")


def put(url, body):
    p = _path(url)
    with open(p, "w", encoding="utf-8") as f:
        json.dump({"ts": time.time(), "body": body}, f)


def clear():
    if os.path.isdir(CACHE_DIR):
        for name in os.listdir(CACHE_DIR):
            os.remove(os.path.join(CACHE_DIR, name))
