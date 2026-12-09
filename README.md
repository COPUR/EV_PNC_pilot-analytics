# EV_PNC_pilot-analytics

Corridor pilot analytics and Go/No-Go evaluation service built with **Java 26 + Spring Boot 4.1.2** under Hexagonal/DDD layering (`ADR-0012 rev 0.5`, `ADR-0021` zero-Python).

## 1. Point of View and value pitch

- **Point of view:** `EV_PNC_pilot-analytics` is the platform's independent measurement and gate-evidence engine — a read-only analytical sink that turns anonymized corridor trip, session, pricing, and coverage feeds into reproducible `KPI-1`–`KPI-7`, `K1`/`K1-H`, and `K8` verdicts.
- **Business value:** Gives the Product Owner, Business Development, and Engineering Lead an auditable, deterministic `GO` / `HOLD` scorecard for the İstanbul–Bodrum corridor pilot without letting unverified station claims, duplicate multi-channel EVSE listings, or raw driver PII corrupt gate decisions.
- **Product value:** Delivers a strict privacy-guarded (`PrivacyGuard`), deterministic A/B cohort (`CohortAssigner`), Union-Find EVSE deduplication (`KpiEngine`), and `ADR-0006` price-competitiveness (`PriceSheetEvaluator`) engine accessible via both `/api/v1/pilot/*` REST endpoints and `--k1-cli` batch reports.

## 2. Exposed services and contracts

The table below reflects the repository manifest state. CI fails if it drifts once manifest automation (`PLT-71` / `PLT-75`) is enabled after the `PLT-76` two-repo pilot.

| Service | Interface (REST / event / MCP) | Version | Exposure (public / partner / internal) | Spec (Swagger / OpenAPI / AsyncAPI / MCP) | ASP catalog |
|---|---|---|---|---|---|
| `pilot-analytics` REST adapter | REST (`POST /api/v1/pilot/kpis`, `POST /api/v1/pilot/price-sheet`, `POST /api/v1/pilot/dashboard`, `/actuator/health/{liveness,readiness}`) | `v1` | internal | pending — OpenAPI `3.1.0` spec file not yet checked in | gated on `PLT-76` pilot |
| `pilot-analytics` batch CLI | Batch CLI (`--k1-cli`) & Kafka sink (`14` upstream topics in `topics.csv`, `0` produced) | `v1` | internal | pending — `AsyncAPI 3.0.0` consumer manifest not yet checked in | gated on `PLT-76` pilot |

## 3. ASP registration (Api-Souq-Plus)

- **Manifest:** none yet — manifest filename (`api-manifest.yaml` / `.api-manifest.yaml`) and schema are governed by `PLT-70` and the `PLT-76` two-repo pilot.
- **Last registered:** not yet registered — ASP catalog integration and automated README badge updates are gated on the `PLT-76` pilot (`EV_PnC_Consent_contracts` + one runtime service); bulk pushes across 81 repositories are prohibited.
- **How it stays current:** Once `PLT-76` lands, a GitHub App scoped exclusively to `COPUR/Api-Souq-Plus` (no cross-repo write PATs) will open or update a per-service shard PR on every push to `main` and every release tag. Re-import is idempotent (unchanged SHA/specs produce no diff), OpenAPI `3.x` is normalized to `3.1`, and this badge/version line will be updated automatically rather than by hand.

## 4. Architecture Vision (BDAT)

- **Vision last reviewed:** `2026-12-04 Europe/Istanbul` — Drafted under `TEL-21` (`application-architect`); pending layer-owner reviews — Business: `business-architect`; Data: `data-architect`; Application: `application-architect`; Technology: `technology-architect`; Pipeline: `cicd-devsecops`. Next review due `2027-06-02` (180-day target-4 cadence).
- **ADRs and diagrams:** [ADR-0006 Guest pricing](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/adr/0006-guest-pricing.md), [ADR-0012 rev 0.5 Runtime](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/architecture/kafka-backend/adr/0012-runtime-and-frameworks.md), [ADR-0013 Personal data on the log](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/architecture/kafka-backend/adr/0013-personal-data-on-the-log.md), [ADR-0021 Zero-Python](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/adr/0021-zero-python-enterprise-stack-guardrail.md), and [KPI definitions (`KPI-1`–`KPI-7`)](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md).

```mermaid
flowchart LR
    Inputs["Batch JSON/CSV & HTTP\n(/api/v1/pilot/*, --k1-cli)"] --> Privacy["PrivacyGuard\nReject PII & raw GPS"]
    Privacy --> Dedup["KpiEngine\nUnion-Find EVSE dedup + KPI-1..KPI-7"]
    Privacy --> Cohort["CohortAssigner\nHMAC-SHA256 CONTROL / TREATMENT"]
    Privacy --> Price["PriceSheetEvaluator\nADR-0006 + K8 15% band"]
    Privacy --> K1["K1CountEngine\nK1 / K1-H coverage"]
    Dedup --> Dash["DashboardBuilder\nGO / HOLD gate scorecard"]
    Price --> Dash
    K1 --> Dash
```

### 4.1 Business (owner: business-architect)

- **Current state:** Implements calculation engines for all seven operational corridor KPIs ([`KPI-1`–`KPI-7`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md)), daily `K1` and `K1-H` channel/family/power-class coverage counting (`CP-ACCESS-003`), deterministic `CONTROL` vs `TREATMENT` cohort assignment (`CP-KPI-002`), `ADR-0006` guest-price margin/band auditing (`K8 <= 15%` above direct card price, margin `<= 20%`), and `GO` / `HOLD` dashboard synthesis.
- **Target vision:** Maintain target depth `4` (`business-depth-map.md`) by running scheduled nightly/daily batch KPI jobs (`C-14`) against live staging/production pilot traffic, reproducing yesterday's KPIs deterministically (`DP-7`), and documenting operator/analyst personas and journeys.
- **Gaps:** Live Kafka/TimescaleDB batch ingestion (`ANA-06` / `C-14`), DPO erasure/privacy audit drill (`ANA-07` / `X-09`), and analyst personas/journeys remain open; `BACKLOG.md` and `TODO.md` still list pre-`ADR-0021` Python file names rather than the current Java 26 modules.

### 4.2 Data (owner: data-architect)

- **Current state:** Pure read-only analytical sink (`0` Kafka topics owned, `14` planned upstream topics in `topics.csv`). `PrivacyGuard` fail-closed rejects raw PII (TCKN, Luhn PAN, Turkish mobile, IBAN, VIN, email) and raw GPS coordinates, coarsening locations into spatial cells (`CP-KPI-004`, `ADR-0013`). `CohortAssigner` applies deterministic HMAC-SHA256 splitting; `KpiEngine` deduplicates multi-channel EVSEs via Union-Find.
- **Target vision:** Consume compacted/fact Kafka topics (`ev.roaming.*`, `ev.hub.*`, `ev.pnc.*`, `ev.payment.*`, `ev.pricing.*`, `ev.trip.*`, `ev.telemetry.*`, `ev.loyalty.*`, `ev.invoice.*`) into rebuildable analytical views (`DP-7`) with verified 90-day H3 resolution-8 coarsening (`CP-KPI-004`).
- **Gaps:** Live Kafka batch consumers and PostgreSQL/TimescaleDB snapshot readers (`ANA-06` / `C-14`) are not yet connected; `X-09` DPO privacy lint & erasure verification drill remains pending.

### 4.3 Application (owner: application-architect)

- **Current state:** Hexagonal/DDD Java 26 application: `com.evpnc.pilotanalytics.domain` (`PrivacyGuard`, `CohortAssigner`, `PriceSheetEvaluator`, `KpiEngine`, `K1CountEngine`, `DashboardBuilder`) has zero Spring/Jackson imports, guarded by `DomainPurityTest`; `com.evpnc.pilotanalytics.adapter` (`PilotAnalyticsController`, `K1ReportService`) exposes `/api/v1/pilot/kpis`, `/api/v1/pilot/price-sheet`, `/api/v1/pilot/dashboard` with RFC 9457 `ProblemDetail` (`DomainExceptionHandler`) and `--k1-cli`. Matches `components_v2_1.csv` (`pilot-analytics`, `Ca=0 Ce=5 I=1.00`, depends on `ocpi-model;telemetry-api;planner-api;payments-api;pricing-api`).
- **Target vision:** API-first `OpenAPI 3.1.0` contract (`openapi/pilot-analytics-v1.yaml`) with `@WebMvcTest` contract-parity validation, `AsyncAPI 3.0.0` consumer declarations, and `EV_PNC_ocpi-model` canonical event consumption.
- **Gaps:** No checked-in `openapi/` contract spec or `api-manifest.yaml` yet; `EV_PNC_pricing` and `EV_PNC_planner` upstream API contracts are not yet wired into live adapters (`ANA-06`).

### 4.4 Technology (owner: technology-architect; cicd-devsecops for the pipeline)

- **Current state:** Java `26` toolchain + Spring Boot `4.1.2` + `io.spring.dependency-management` `1.1.7` + Gradle `9.8.2` + Checkstyle `10.26.1` (`maxWarnings = 0`) + `-Xlint:all -Werror` + Spring MVC with virtual threads (`ADR-0012 rev 0.5`, `ADR-0021` zero-Python). CI runs `./gradlew clean check --no-daemon` (`.github/workflows/test.yml`), `EV_PNC_infra-modules@f00e29f8` (`forbid-python: true`, `gitleaks`), and `review / verdict` pinned to `36e19a31` (`req-id-pattern: ""`).
- **Target vision:** Add a non-root pinned container `Dockerfile` scanned by `COPUR/cvedetector`, enforce JaCoCo `>= 85%` coverage gate, emit OpenTelemetry `traceparent` metrics/traces (`ADR-0022`, `ADR-0023`), and deploy batch jobs to Türkiye dual-region Managed Kubernetes (`tr-istanbul-1` + `tr-ankara-1`, `ADR-0020`) scaling to zero off-peak (`TP-9`).
- **Gaps:** No `Dockerfile` on `main`, no JaCoCo coverage verification plugin in `build.gradle`, and no scheduled Kubernetes CronJob / Helm chart wiring in `EV_PNC_infra` yet.

## 5. Domain position, rules, KPIs and compliance

- **Domain position:** `Telemetry / Corridor Pilot Analytics` (`EV_PNC_pilot-analytics`, Supporting domain, target depth `4`). Upstream neighbours: `EV_PNC_ocpi-model` (Published Language), `EV_PNC_telemetry`, `EV_PNC_planner`, `EV_PNC_payments`, `EV_PNC_pricing` (Conformist read-only consumer of `14` event topics and batch inputs). Downstream consumers: Product Owner / Gate Decision `G-04` (reports only; zero runtime dependencies).
- **Key business rules:**
  - `CP-ACCESS-003` (`K1` / `K1-H`): Daily count of reachable EVSEs per channel (`Hubject`, bilateral `OCPI`, `AD_HOC_USER`), route family (`M`, `A1`–`A4`), and power class (`AC`, `DC < 150 kW`, `DC >= 150 kW`), excluding unverified `user_listed` candidates (`k1_evidence: false`).
  - `CP-PRICE-001..002` / `ADR-0006` (`K8`): Enforce margin `<= 20%` (until `TR-06`) and flag EVSEs where guest price exceeds direct card price by `> 15%`.
  - `CP-KPI-002`: Deterministic HMAC-SHA256 `CONTROL` / `TREATMENT` cohort assignment split across normal and peak calendar periods (`CP-PEAK-001`).
  - `CP-KPI-004` / `ADR-0013` / `DP-5`: Fail-closed rejection of PII and raw GPS (`PrivacyGuard`) with spatial cell coarsening.
  - `DP-7`: Batch KPI jobs are deterministic and idempotent (`KpiEngine` Union-Find order-independent merge) so replaying yesterday's inputs reproduces yesterday's metrics.
- **KPIs ([EV_PNC_docs `KPI-1`–`KPI-7`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md)):**
  - [`KPI-1`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Average waiting time (`<= 8 min` normal, `<= 15 min` peak)
  - [`KPI-2`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Total trip duration variance (`<= 12%`)
  - [`KPI-3`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Plug&Charge session success rate (`>= 85%` pilot, `>= 95%` prod)
  - [`KPI-4`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Alternative detour adoption rate (`>= 20%` peak)
  - [`KPI-5`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Guest (`AD_HOC_USER`) conversion rate (`>= 40%`)
  - [`KPI-6`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Power-sharing drop (`<= 25%`)
  - [`KPI-7`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md#kpi-tan%C4%B1mlar%C4%B1): Live data coverage (`>= 70%` within 15 min)
  - Plus Go/No-Go gate metrics `K1`, `K1-H`, and `K8` ([go-no-go.md](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/go-no-go.md)).
- **Regulatory notes:** `KVKK Law No. 6698` & `RC-NFR-002` (Türkiye residency, pseudonymous trip IDs only, spatial coarsening after 90 days per `CP-KPI-004`). DPO sign-off on erasure/aggregation (`X-09` / `ANA-07`) and `TR-06` pricing tier confirmation remain open.
- **Requirements:** [EV_PNC_docs `spec.md`](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/spec.md) (`CP-KPI-001..004`, `CP-ACCESS-003`, `CP-PRICE-001..003`), [kpis.md](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/kpis.md), [tasks.md](https://github.com/COPUR/EV_PNC_docs/blob/main/docs/pilot/tasks.md) (`T-CP-16`, `T-CP-19`, `T-CP-20`), and [BACKLOG.md](BACKLOG.md).
- **Business-depth rating:** `4` (Target `4`) — last reviewed `2026-12-04 Europe/Istanbul` by `application-architect` (`TEL-21`, pending `business-architect` and remaining BDAT layer-owner reviews). Next pass due `2027-06-02` (or when `ANA-06`/`ANA-07` land).

## Architecture (Hexagonal / DDD)

- `com.evpnc.pilotanalytics.domain` (zero Spring/Jackson imports, guarded by `DomainPurityTest`):
  - `PrivacyGuard` — rejects raw PII (TCKN, Luhn PAN, Turkish mobile, IBAN, VIN, email) and raw GPS (`lat`/`lon`), coarsening coordinates into grid cells.
  - `CohortAssigner` — deterministic HMAC-SHA256 `CONTROL` / `TREATMENT` assignment.
  - `PriceSheetEvaluator` — `ADR-0006` guest price calculation and K8 `<= 15%` direct-card band evaluation.
  - `KpiEngine` — order-independent Union-Find EVSE deduplication and `KPI-1`..`KPI-7` overall and cohort aggregations.
  - `K1CountEngine` — `K1` / `K1-H` corridor coverage evidence evaluation.
  - `DashboardBuilder` — executive `GO` / `HOLD` dashboard synthesis.
- `com.evpnc.pilotanalytics.adapter`:
  - `PilotAnalyticsController` — REST endpoints under `/api/v1/pilot/*` with RFC 9457 `ProblemDetail` handling and `/actuator/health/{liveness,readiness}` on virtual threads.
  - `K1ReportService` — JSON index / CSV channel loader and batch CLI (`--k1-cli`).

## Owning Squad

- **Squad:** TEL Telemetry (`telemetry squad`, Kaneo board `TEL`)
- **Maintainer:** `telemetry-agent`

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
