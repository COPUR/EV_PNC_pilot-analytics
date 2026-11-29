"""Go/No-Go and daily pilot KPI dashboard exporter (JSON & Markdown)."""

from __future__ import annotations

import json
from pathlib import Path


def evaluate_kpi_statuses(kpis: dict) -> dict[str, dict]:
    """Compare computed overall/peak KPIs against pilot target thresholds."""
    overall = kpis.get("overall", {})
    peak = kpis.get("by_period", {}).get("peak", {})

    def _status(val: float | None, ok: bool) -> str:
        if val is None:
            return "NO_DATA"
        return "PASS" if ok else "FAIL"

    k1 = overall.get("KPI-1")
    k1_peak = peak.get("KPI-1")
    k2 = overall.get("KPI-2")
    k3 = overall.get("KPI-3")
    k4_peak = peak.get("KPI-4") if peak.get("KPI-4") is not None else overall.get("KPI-4")
    k5 = overall.get("KPI-5")
    k6 = overall.get("KPI-6")
    k7 = overall.get("KPI-7")

    return {
        "KPI-1": {
            "value": k1,
            "peak_value": k1_peak,
            "target": "<= 8.0 min (peak <= 15.0 min)",
            "status": _status(k1, k1 is not None and k1 <= 8.0 and (k1_peak is None or k1_peak <= 15.0)),
        },
        "KPI-2": {"value": k2, "target": "<= 0.12", "status": _status(k2, k2 is not None and k2 <= 0.12)},
        "KPI-3": {"value": k3, "target": ">= 0.85", "status": _status(k3, k3 is not None and k3 >= 0.85)},
        "KPI-4": {"value": k4_peak, "target": ">= 0.20 (peak)", "status": _status(k4_peak, k4_peak is not None and k4_peak >= 0.20)},
        "KPI-5": {"value": k5, "target": ">= 0.40", "status": _status(k5, k5 is not None and k5 >= 0.40)},
        "KPI-6": {"value": k6, "target": "<= 0.25", "status": _status(k6, k6 is not None and k6 <= 0.25)},
        "KPI-7": {"value": k7, "target": ">= 0.70", "status": _status(k7, k7 is not None and k7 >= 0.70)},
    }


def build_dashboard(
    *,
    as_of: str,
    k1_report: dict,
    kpis: dict,
    price_sheet: dict | None = None,
) -> dict:
    """Assemble the daily Go/No-Go and KPI dashboard payload."""
    kpi_statuses = evaluate_kpi_statuses(kpis)
    gates = dict(k1_report.get("gates", {}))
    if price_sheet is not None:
        k8_ok = price_sheet.get("passes_k8_average")
        gates["K8"] = {
            "status": "OPEN" if k8_ok is None else ("PASS" if k8_ok else "FAIL"),
            "average_premium_ratio": price_sheet.get("average_premium_ratio"),
            "flagged_count": price_sheet.get("flagged_count", 0),
        }

    gate_statuses = [g.get("status") for g in gates.values()]
    if any(s == "FAIL" for s in gate_statuses):
        verdict = "NO_GO"
    elif any(s == "OPEN" for s in gate_statuses):
        verdict = "CONDITIONAL"
    else:
        verdict = "GO"

    return {
        "as_of": as_of,
        "verdict": verdict,
        "gates": gates,
        "kpi_statuses": kpi_statuses,
        "kpis": kpis,
        "price_sheet": price_sheet,
    }


def render_markdown(dashboard: dict) -> str:
    """Render a concise Go/No-Go and KPI summary in Markdown."""
    lines = [
        f"# Corridor Pilot Dashboard ({dashboard['as_of']})",
        "",
        f"**Gate verdict:** `{dashboard['verdict']}`",
        "",
        "## Gates",
        "| Gate | Status |",
        "|---|---|",
    ]
    for name, info in sorted(dashboard.get("gates", {}).items()):
        lines.append(f"| {name} | {info.get('status', 'UNKNOWN')} |")

    lines += ["", "## Operational KPIs", "| KPI | Value | Target | Status |", "|---|---|---|---|"]
    for code, info in sorted(dashboard.get("kpi_statuses", {}).items()):
        val = "n/a" if info["value"] is None else f"{info['value']}"
        lines.append(f"| {code} | {val} | {info['target']} | {info['status']} |")
    lines.append("")
    return "\n".join(lines)


def export_dashboard(dashboard: dict, *, json_path: Path, md_path: Path) -> None:
    """Write deterministic JSON and Markdown dashboard artifacts."""
    json_path.parent.mkdir(parents=True, exist_ok=True)
    md_path.parent.mkdir(parents=True, exist_ok=True)
    json_path.write_text(json.dumps(dashboard, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    md_path.write_text(render_markdown(dashboard), encoding="utf-8")
