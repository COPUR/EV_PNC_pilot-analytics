"""Pilot KPI-1..KPI-7 batch jobs and Union-Find EVSE deduplication (CP-KPI-001..004, C-02/C-03)."""

from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass
from typing import Iterable

from pilot_analytics.privacy import assert_no_pii, assert_pseudonymous_id

KPI_TARGETS = {
    "KPI-1": {"unit": "minutes", "normal_max": 8.0, "peak_max": 15.0},
    "KPI-2": {"unit": "ratio", "max": 0.12},
    "KPI-3": {"unit": "ratio", "pilot_min": 0.85, "prod_min": 0.95},
    "KPI-4": {"unit": "ratio", "peak_min": 0.20},
    "KPI-5": {"unit": "ratio", "min": 0.40},
    "KPI-6": {"unit": "ratio", "max": 0.25},
    "KPI-7": {"unit": "ratio", "min": 0.70},
}


class UnionFind:
    """Disjoint-set structure with union-by-rank and path compression for EVSE deduplication."""

    def __init__(self, items: Iterable[str] = ()) -> None:
        self.parent: dict[str, str] = {}
        self.rank: dict[str, int] = {}
        for item in items:
            self.add(item)

    def add(self, x: str) -> None:
        if x not in self.parent:
            self.parent[x] = x
            self.rank[x] = 0

    def find(self, x: str) -> str:
        self.add(x)
        root = x
        while self.parent[root] != root:
            root = self.parent[root]
        while self.parent[x] != root:
            nxt = self.parent[x]
            self.parent[x] = root
            x = nxt
        return root

    def union(self, a: str, b: str) -> str:
        ra, rb = self.find(a), self.find(b)
        if ra == rb:
            return ra
        if self.rank[ra] < self.rank[rb]:
            ra, rb = rb, ra
        self.parent[rb] = ra
        if self.rank[ra] == self.rank[rb]:
            self.rank[ra] += 1
        return ra


@dataclass(frozen=True)
class EvseCandidate:
    """One EVSE sighting from EPDK, Sarj@TR, OCPI, or Hubject for deduplication."""

    uid: str
    source: str
    operator: str
    cell_id: str
    power_type: str
    max_power_kw: float


def deduplicate_evses(
    candidates: list[EvseCandidate], *, power_tolerance_kw: float = 5.0
) -> dict[str, list[str]]:
    """Block by (cell_id, normalized operator, power_type) and merge via Union-Find.

    Returns canonical_root -> sorted list of merged EVSE UIDs. Deterministic across input order.
    """
    ordered = sorted(candidates, key=lambda c: c.uid)
    uf = UnionFind(c.uid for c in ordered)
    blocks: dict[tuple[str, str, str], list[EvseCandidate]] = defaultdict(list)
    for c in ordered:
        key = (c.cell_id.strip().upper(), c.operator.strip().lower(), c.power_type.strip().upper())
        blocks[key].append(c)

    for group in blocks.values():
        for i in range(len(group)):
            for j in range(i + 1, len(group)):
                if abs(group[i].max_power_kw - group[j].max_power_kw) <= power_tolerance_kw:
                    uf.union(group[i].uid, group[j].uid)

    clusters: dict[str, list[str]] = defaultdict(list)
    for c in ordered:
        clusters[uf.find(c.uid)].append(c.uid)

    normalized: dict[str, list[str]] = {}
    for members in clusters.values():
        members_sorted = sorted(set(members))
        normalized[members_sorted[0]] = members_sorted
    return dict(sorted(normalized.items()))


def compute_kpis(
    *,
    sessions: list[dict] = (),  # type: ignore[assignment]
    trips: list[dict] = (),  # type: ignore[assignment]
    pnc_attempts: list[dict] = (),  # type: ignore[assignment]
    guest_offers: list[dict] = (),  # type: ignore[assignment]
    power_sharing_samples: list[dict] = (),  # type: ignore[assignment]
    coverage_records: list[dict] = (),  # type: ignore[assignment]
) -> dict:
    """Compute KPI-1..KPI-7 deterministically with privacy checks and slice breakdowns."""
    for bucket_name, records in (
        ("sessions", sessions),
        ("trips", trips),
        ("pnc_attempts", pnc_attempts),
        ("guest_offers", guest_offers),
        ("power_sharing_samples", power_sharing_samples),
        ("coverage_records", coverage_records),
    ):
        for rec in records:
            assert_no_pii(rec, path=bucket_name)
            for id_field in ("trip_id", "driver_ref", "session_id"):
                if id_field in rec and rec[id_field] is not None:
                    assert_pseudonymous_id(str(rec[id_field]), field_name=f"{bucket_name}.{id_field}")

    def _agg(rows: list[dict]) -> dict:
        return {
            "KPI-1": _kpi1(rows),
            "KPI-2": _kpi2(rows),
            "KPI-3": _kpi3(rows),
            "KPI-4": _kpi4(rows),
            "KPI-5": _kpi5(rows),
            "KPI-6": _kpi6(rows),
            "KPI-7": _kpi7(rows),
        }

    all_rows = (
        [{"_kind": "session", **r} for r in sessions]
        + [{"_kind": "trip", **r} for r in trips]
        + [{"_kind": "pnc", **r} for r in pnc_attempts]
        + [{"_kind": "guest", **r} for r in guest_offers]
        + [{"_kind": "power", **r} for r in power_sharing_samples]
        + [{"_kind": "coverage", **r} for r in coverage_records]
    )

    overall = _agg(all_rows)
    by_period = _split_by(all_rows, "period", default="normal", agg_fn=_agg)
    by_family = _split_by(all_rows, "family", default="UNASSIGNED", agg_fn=_agg)
    by_cluster = _split_by(all_rows, "cluster", default="UNASSIGNED", agg_fn=_agg)
    by_cohort = _split_by(all_rows, "cohort", default="UNASSIGNED", agg_fn=_agg)

    return {
        "overall": overall,
        "by_period": by_period,
        "by_family": by_family,
        "by_cluster": by_cluster,
        "by_cohort": by_cohort,
    }


def _split_by(rows: list[dict], field: str, *, default: str, agg_fn) -> dict[str, dict]:
    grouped: dict[str, list[dict]] = defaultdict(list)
    for r in rows:
        val = r.get(field) or default
        grouped[str(val)].append(r)
    return {k: agg_fn(v) for k, v in sorted(grouped.items())}


def _kpi1(rows: list[dict]) -> float | None:
    waits = [float(r["wait_minutes"]) for r in rows if r["_kind"] == "session" and "wait_minutes" in r]
    return round(sum(waits) / len(waits), 4) if waits else None


def _kpi2(rows: list[dict]) -> float | None:
    devs = []
    for r in rows:
        if r["_kind"] == "trip" and "planned_minutes" in r and "actual_minutes" in r:
            planned = float(r["planned_minutes"])
            if planned > 0:
                devs.append(abs(float(r["actual_minutes"]) - planned) / planned)
    return round(sum(devs) / len(devs), 4) if devs else None


def _kpi3(rows: list[dict]) -> float | None:
    attempts = [r for r in rows if r["_kind"] == "pnc"]
    if not attempts:
        return None
    ok = sum(1 for r in attempts if r.get("success") is True)
    return round(ok / len(attempts), 4)


def _kpi4(rows: list[dict]) -> float | None:
    offered = [r for r in rows if r["_kind"] == "trip" and r.get("alternative_offered")]
    if not offered:
        return None
    chosen = sum(1 for r in offered if r.get("alternative_selected"))
    return round(chosen / len(offered), 4)


def _kpi5(rows: list[dict]) -> float | None:
    offers = [r for r in rows if r["_kind"] == "guest"]
    if not offers:
        return None
    completed = sum(1 for r in offers if r.get("completed_ad_hoc"))
    return round(completed / len(offers), 4)


def _kpi6(rows: list[dict]) -> float | None:
    single = [float(r["avg_power_kw"]) for r in rows if r["_kind"] == "power" and r.get("concurrent_vehicles", 1) == 1]
    multi = [float(r["avg_power_kw"]) for r in rows if r["_kind"] == "power" and r.get("concurrent_vehicles", 1) > 1]
    if not single or not multi:
        return None
    avg_single = sum(single) / len(single)
    if avg_single <= 0:
        return None
    avg_multi = sum(multi) / len(multi)
    return round(1.0 - (avg_multi / avg_single), 4)


def _kpi7(rows: list[dict]) -> float | None:
    cov = [r for r in rows if r["_kind"] == "coverage" and r.get("k1_eligible", True)]
    if not cov:
        return None
    live = sum(1 for r in cov if r.get("live_within_15m"))
    return round(live / len(cov), 4)
