# EV_PNC_pilot-analytics

Deterministic pilot measurement, privacy enforcement, cohort assignment, guest price competition auditing, and Go/No-Go reporting for the İstanbul–Bodrum EV Plug & Charge corridor pilot.

**Runtime:** Python >= 3.12 (standard library only for all core modules and `unittest` suite).

## Modules

| Module | Purpose | Spec / Card |
|---|---|---|
| `pilot_analytics.evidence.k1_count` | Daily K1 & K1-H reachable EVSE evidence counter across channels, families, and power classes | `C-03`, `T-CP-16`, `CP-ACCESS-003` |
| `pilot_analytics.privacy` | Strict pseudonymous-ID & payload guard rejecting email, TCKN, phone, VIN, IBAN, Luhn PAN, and raw GPS coordinates + 90-day cell coarsening | `CP-KPI-004`, `ADR-0013` |
| `pilot_analytics.assignment` | Deterministic HMAC-SHA256 `CONTROL` / `TREATMENT` cohort assignment keyed by pseudonymous `driver_ref` | `CP-KPI-002` |
| `pilot_analytics.price_sheet` | ADR-0006 TL/kWh guest price formula, 20% margin cap check, and >15% direct card premium flagging | `CP-PRICE-001..003`, `ADR-0006` |
| `pilot_analytics.kpis` | Batch KPI-1..KPI-7 aggregation split by family, cluster, normal/peak, and cohort + Union-Find cross-source EVSE deduplication | `CP-KPI-001`, `CP-DATA-005`, `C-02` |
| `pilot_analytics.dashboard` | Daily Go/No-Go verdict (`GO`/`CONDITIONAL`/`NO_GO`) and JSON/Markdown dashboard exporter | `T-CP-19`, `go-no-go.md` |

## Quickstart

```bash
# Run full stdlib unittest suite without writing bytecode caches
PYTHONPATH=src PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests -v

# Run K1 evidence report on sample corridor index & channels
PYTHONPATH=src PYTHONDONTWRITEBYTECODE=1 python3 -m pilot_analytics.evidence.k1_count \
  --index evidence/samples/index-sample.json \
  --channels evidence/samples/channels-sample.csv \
  --as-of 2026-11-03 \
  --json-out /tmp/k1.json \
  --md-out /tmp/k1.md
```

## Governance & CI

- Apache-2.0 licensed (`LICENSE`); zero third-party runtime dependencies.
- CI executes `python3 -m unittest discover -s tests -v`, `gitleaks`, `audit.py`, and AI PR review (`review / verdict`).
