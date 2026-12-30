"""Render verified claims as text and JSON."""
import json


def as_json(topic, claims, conflicts, overall, grade):
    return json.dumps({
        "topic": topic,
        "overall_confidence": overall,
        "grade": grade,
        "claim_count": len(claims),
        "conflict_count": len(conflicts),
        "claims": claims,
        "conflicts": conflicts,
    }, indent=2, ensure_ascii=False)


def as_text(topic, claims, conflicts, overall, grade, top_n=15):
    lines = []
    lines.append(f"Topic: {topic}")
    lines.append(f"Confidence: {overall} ({grade})")
    lines.append(f"Claims: {len(claims)}  Conflicts: {len(conflicts)}")
    lines.append("")
    lines.append("Top claims:")
    ranked = sorted(claims, key=lambda c: c.get("confidence", 0), reverse=True)
    for c in ranked[:top_n]:
        tag = c.get("status", "?")
        if c.get("conflict"):
            tag += ", conflict"
        domains = ", ".join(c.get("domains", [])[:3])
        lines.append(f"  [{tag}] ({c.get('confidence', 0)}) {c['text']}")
        if domains:
            lines.append(f"      sources: {domains}")
    if conflicts:
        lines.append("")
        lines.append("Conflicts:")
        for cf in conflicts:
            lines.append(f"  topic: {cf['key']}")
            for v in cf["variants"]:
                lines.append(f"    - {v['text']}  ({', '.join(v['domains'])})")
    return "\n".join(lines)
