"""Cricbuzz primary fetcher for cricket scores."""
import json
import urllib.request

CRICBUZZ_BASE = "https://www.cricbuzz.com"
HEADERS = {"User-Agent": "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36"}


def fetch(path, timeout=10):
    url = CRICBUZZ_BASE + path
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read().decode("utf-8", errors="replace")


def live_scores():
    """Return raw HTML of the live cricket scores page."""
    return fetch("/cricket-match/live-scores")


def is_alive(html):
    """Basic sanity check that Cricbuzz returned real content, not an error page."""
    if not html or len(html) < 2000:
        return False
    markers = ("live", "score", "match", "cricket")
    return any(m in html.lower() for m in markers)


def get_cricket_scores():
    html = live_scores()
    if not is_alive(html):
        return {"ok": False, "source": "cricbuzz.com", "reason": "empty or error response"}
    return {"ok": True, "source": "cricbuzz.com", "html": html}
