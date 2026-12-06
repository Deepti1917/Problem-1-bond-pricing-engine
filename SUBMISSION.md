# SUBMISSION.md

## 1. Overview

A Java 21 bond pricing engine built in four gated stages. It computes clean price, dirty price, accrued interest, modified duration, convexity and yield elasticity. A Spring Boot 3.3.5 layer provides REST endpoints and a virtual-thread batch service. A Docker image runs an automated audit and a 10,000-bond benchmark end to end.

**Stack:** Java 21, Spring Boot 3.3.5, Maven, big-math 2.3.2, Jollyday 2.24.0 (offline calendars), HdrHistogram 2.2.2, JUnit 5 with MockMvc, Docker (`maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre-alpine`).

## 2. Stage Summary

| Stage | Delivered |
|---|---|
| 1 | Domain records (`BondRequest`, `CashFlowPeriod`, `PricingResult`, `BatchItemResult`), rolling rules (Unadjusted, Following, Modified Following), day counts (30/360 US, ACT/360, ACT/365, ACT/ACT ISDA) |
| 2 | `ScheduleGenerator`, `BondPricingEngine` (stateless, no Spring annotations) |
| 3 | `BondInvariantTest` covering 5 mathematical and business-day invariants |
| 4 | `BatchPricingService`, `BondController`, `BenchmarkCliRunner`, multi-stage Dockerfile, Makefile |

## 3. Numerical Guarantees

- All calculations use `BigDecimal` at `MathContext.DECIMAL128`, with no `double` or `float`.
- Output is rounded once at the boundary: scale 8, `RoundingMode.HALF_EVEN`.
- `clean = dirty - accrued` is enforced at the boundary, so `clean + accrued == dirty` to 8 decimal places.
- Discount factors use `BigDecimalMath.pow`.
- Modified duration and convexity use a central finite difference (`dy = 0.0001`). Yield elasticity is `Ep = -D_mod * y`, with `Ep = 0` when `y == 0`.

## 4. Date Separation

- **Coupon cash flow `CF_i`:** unadjusted dates.
- **Accrued interest:** unadjusted `T_prev` to rolled `T_settle`. It is 0 on coupon dates and for zero-coupon bonds.
- **Discounting `t_i`:** rolled dates.
- The schedule is generated backward from maturity using `k * (12 / frequency)` months, which prevents month-end drift.

## 5. Batch & API Layer

- `BatchPricingService` uses `Executors.newVirtualThreadPerTaskExecutor()` bounded by `Semaphore(256)`.
- Results keep input order 0..N-1, each item has its own try/catch, and batches are capped at 10,000.
- Latency percentiles come from HdrHistogram.
- Endpoints are `POST /api/v1/bonds/price`, `/schedule` and `/batch-price`.
- Status behavior: `400 VALIDATION_ERROR`, `413 BATCH_LIMIT_EXCEEDED`, and `200` with per-item errors in batch mode.
- Logging is metadata only, with no request bodies or per-bond values.

## 6. Verified Results

**JUnit 5: 23/23 passing, 0 failures, 0 errors** (`Stage1FoundationTest` 10, `Stage2PricingEngineTest` 5, `BondInvariantTest` 5, `Stage4BatchAndApiTest` 3).

**Docker `--benchmark` audit: 6/6 invariants PASS**
1. 30/360 US and Modified Following rollback
2. Par-bond exactness (`100.00000000`)
3. Cash-flow and clean + accrued reconciliation
4. Zero-coupon closed-form parity
5. Price-yield strict monotonicity
6. Taylor shock accuracy (+1 bp / +100 bps)

**10,000-bond benchmark** (succeeded 10,000, failed 0):

| Metric | Value |
|---|---|
| Total wall time | 18,359.386 ms |
| Throughput | 544.7 bonds/sec |
| p50 | 15.767 ms |
| p95 | 59.007 ms |
| p99 | 99.967 ms |

This is under the 30-second target. Application boot time was 3.014 s with zero external network calls.

## 7. Run Instructions

```bash
# Build, audit and benchmark
docker build -t bond-pricing-engine . && docker run --rm bond-pricing-engine

# REST API server
docker run --rm -p 8080:8080 bond-pricing-engine --server.port=8080

# Tests
mvn clean test
```

## 8. AI-Assisted Engineering & Bug Catches

**30/360 US Non-EOM mismatch.**
- A hand-calculated test fixture asserted `30/360` for `2025-01-31` to `2025-03-01`.
- `Thirty360Convention` computed `D1' = min(31, 30) = 30` and `D2' = 1`. That gives `30*(3-1) + (1-30) = 31/360`.
- I checked the implementation against the specified two-step rule (`D2' = 30` iff `D2 == 31 && D1' == 30`) and corrected the fixture to `31`, not the code.
- The Stage 3 prompt claimed `D1=30, D2=31` yields 1 day. Under the same rule, `D1'=30` and `D2'=30` give `0/360`. `D1=29, D2=31` gives `2/360`.
- `BondInvariantTest` asserts the spec-correct values.

**Jollyday `ServiceLoader` failure.**
- `HolidayManager.getInstance(...)` threw `IllegalStateException: Cannot instantiate datasource instance because there is no implementations`, caused by `JacksonConfigurationService` failing to instantiate.
- The first fix added `jackson-dataformat-xml`, `jackson-datatype-jsr310`, `jackson-module-jakarta-xmlbind-annotations` and `jakarta.xml.bind-api`. The failure persisted.
- Inspecting the `jollyday-jackson-2.24.0` POM showed it pulls in Jackson 3 (`tools.jackson.dataformat:jackson-dataformat-xml:3.2.4`), which needs `jackson-annotations:2.22`. Spring Boot 3.3.5's BOM had downgraded it to `2.17.2`.
- Pinning `com.fasterxml.jackson.core:jackson-annotations:2.22` fixed it, with no extra libraries, and holiday calendars stay fully offline.

**MockMvc 404s in Stage 4.**
- All three `Stage4BatchAndApiTest` endpoints returned 404 while the 20 earlier tests passed. MockMvc routes by URL string, so `javac` could not flag a controller that was not registered.
- I verified `BondController` sat in `com.yubi.bondengine.api` under the `@SpringBootApplication` root package with `@RestController`. After `mvn clean test`, all 23 tests passed.

## 9. Scope

Everything above was built and verified in the Stage 1–4 logs. No UI or other features were built.