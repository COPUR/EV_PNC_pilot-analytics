# EV_PNC_pilot-analytics

Corridor pilot analytics and evaluation service built with **Java 26 + Spring Boot 4.1.2** under Hexagonal/DDD layering (`ADR-0012 rev 0.5`, `ADR-0021` zero-Python).

## Owning Squad

- **Squad:** TEL Telemetry (`telemetry squad`, Kaneo board `TEL`)
- **Maintainer:** `telemetry-agent`

## Architecture (Hexagonal / DDD)

```mermaid
flowchart LR
    HTTP["PilotAnalyticsController\n/api/v1/pilot/*"] --> Domain
    CLI["K1ReportService\n--k1-cli"] --> Domain
    subgraph Domain["com.evpnc.pilotanalytics.domain (pure Java)"]
        PG["PrivacyGuard"]
        CA["CohortAssigner"]
        PS["PriceSheetEvaluator"]
        KPI["KpiEngine"]
        K1["K1CountEngine"]
        DB["DashboardBuilder"]
    end
    Domain --> Out["KPI / Price Sheet / GO-HOLD Dashboard\nRFC 9457 ProblemDetail on guardrail errors"]
```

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

## How to Run

**Prerequisites:** Java 26 (Gradle wrapper `./gradlew` is included).

### HTTP service

```bash
./gradlew bootRun --no-daemon
```

Or build and run the executable JAR:

```bash
./gradlew bootJar --no-daemon
java -jar build/libs/ev-pnc-pilot-analytics-0.1.0.jar
```

Exposed endpoints:
- `GET /actuator/health/liveness` and `GET /actuator/health/readiness`
- `POST /api/v1/pilot/kpis`
- `POST /api/v1/pilot/price-sheet`
- `POST /api/v1/pilot/dashboard`

### Offline K1 evidence CLI (`--k1-cli`)

```bash
./gradlew bootRun --no-daemon --args="--k1-cli --index evidence/samples/index-sample.json --channels evidence/samples/channels-sample.csv --as-of 2026-11-03 --json-out build/k1.json --md-out build/k1.md"
```

See [docs/k1-count.md](docs/k1-count.md) for K1 / K1-H gate definitions and input CSV/JSON schema details.

## How to Test

Run the full CI verification suite (Checkstyle lint, unit tests, domain purity test, and end-to-end HTTP smoke test):

```bash
./gradlew clean check --no-daemon
```

Run JUnit 5 tests only:

```bash
./gradlew test --no-daemon
```

Run the end-to-end HTTP smoke test (`PilotAnalyticsSmokeTest`):

```bash
./gradlew test --tests com.evpnc.pilotanalytics.PilotAnalyticsSmokeTest --no-daemon
```

Run Checkstyle lint only:

```bash
./gradlew checkstyleMain checkstyleTest --no-daemon
```

## CI and Guardrails

- Every pull request runs Checkstyle lint + JUnit 5 tests (`test.yml`), gitleaks secrets scan + repository hygiene (`auditor.yml`), and automated PR review (`review.yml`).
- `main` is protected; only the CI/CD agent merges approved green pull requests.

Apache-2.0.
