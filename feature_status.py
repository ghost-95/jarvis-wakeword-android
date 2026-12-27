import json, os
from datetime import datetime

STATUS_FILE = "jarvis_status.json"
_LIVE_PROVIDERS = {}

def register_feature_provider(name, fn):
    _LIVE_PROVIDERS[name.strip().lower().replace(" ", "_")] = fn

def update_feature_status(name, status, summary, active=0, completed=0, failed=0, errors=None):
    key = name.strip().lower().replace(" ", "_")
    data = json.load(open(STATUS_FILE)) if os.path.exists(STATUS_FILE) else {}
    data[key] = {
        "feature": name,
        "status": status,
        "summary": summary,
        "counts": {"active": active, "completed": completed, "failed": failed},
        "recent_errors": (errors or [])[-5:],
        "updated_at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
    }
    json.dump(data, open(STATUS_FILE, "w"), indent=2)

def get_feature_status(feature_name: str) -> dict:
    """Get live status, counts, and recent errors for any Jarvis feature."""
    key = feature_name.strip().lower().replace(" ", "_")
    merged = json.load(open(STATUS_FILE)) if os.path.exists(STATUS_FILE) else {}
    for k, fn in _LIVE_PROVIDERS.items():
        merged[k] = fn()
    if key in ("all", "everything", "jarvis"):
        return merged
    for k, v in merged.items():
        if key in k or k in key:
            return v
    return {"status": "UNKNOWN", "available": list(merged.keys())}
