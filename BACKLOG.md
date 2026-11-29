# EV_PNC_pilot-analytics — TOGAF ADM & SDLC Backlog

## Completed (Wave 1)
- [x] **ANA-01 (`C-03`, `T-CP-16`, `CP-ACCESS-003`)**: Daily K1 & K1-H evidence counter CLI (`k1_count.py`) with sample datasets and gate evaluation.
- [x] **ANA-02 (`CP-KPI-004`, `ADR-0013`)**: `privacy.py` rejecting email, TCKN, phone, VIN, IBAN, PAN, and raw GPS coordinates, plus spatial cell coarsening.
- [x] **ANA-03 (`CP-KPI-002`)**: `assignment.py` deterministic HMAC-SHA256 `CONTROL` / `TREATMENT` enrolment split.
- [x] **ANA-04 (`CP-PRICE-001..003`, `ADR-0006`)**: `price_sheet.py` TL/kWh guest price computation, 20% margin cap enforcement, and >15% direct-card band audit.
- [x] **ANA-05 (`T-CP-19`, `CP-KPI-001`, `C-02`)**: `kpis.py` (KPI-1..KPI-7 + Union-Find deduplication) and `dashboard.py` Go/No-Go exporter with stdlib `unittest` coverage.

## Next Waves (Wave 2–3)
- [ ] **ANA-06 (`C-14`)**: Connect batch KPI jobs to read the 14 Kafka topics / TimescaleDB snapshots in staging and verify yesterday-replay determinism.
- [ ] **ANA-07 (`X-09`)**: Run DPO privacy lint & erasure verification against sample exported pilot bundles.
