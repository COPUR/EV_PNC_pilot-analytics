# EV_PNC_pilot-analytics

Corridor pilot analytics and evaluation service built with **Java 26 + Spring Boot 4.1.2** under Hexagonal/DDD layering (`ADR-0012 rev 0.5`, `ADR-0021` zero-Python).

## Architecture (Hexagonal / DDD)

- `com.evpnc.pilotanalytics.domain` (zero Spring/Jackson imports, guarded by `DomainPurityTest`):
  - `PrivacyGuard` — rejects raw PII (TCKN, Luhn PAN, Turkish mobile, IBAN, VIN, email) and raw GPS (`lat`/`lon`), coarsening coordinates into grid cells.
  - `CohortAssigner` — deterministic HMAC-SHA256 `CONTROL` / `TREATMENT` assignment.
  - `PriceSheetEvaluator` — `ADR-0006` guest price calculation and K8 <= 15% direct-card band evaluation.
  - `KpiEngine` — order-independent Union-Find EVSE deduplication and `KPI-1`..`KPI-7` overall and cohort aggregations.
  - `K1CountEngine` — K1 / K1-H corridor coverage evidence evaluation.
  - `DashboardBuilder` — executive `GO` / `HOLD` dashboard synthesis.
- `com.evpnc.pilotanalytics.adapter`:
  - `PilotAnalyticsController` — REST endpoints under `/api/v1/pilot/*` with RFC 9457 `ProblemDetail` handling and `/actuator/health/{liveness,readiness}` on virtual threads.
  - `K1ReportService` — JSON index / CSV channel loader and batch CLI (`--k1-cli`).

## Verification

```bash
./gradlew clean check --no-daemon
```

Apache-2.0.
