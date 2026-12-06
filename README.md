# Bond Pricing Engine

A Java 21 bond pricing engine that uses `BigDecimal` at `MathContext.DECIMAL128` throughout. It computes clean/dirty price, accrued interest, modified duration, convexity and yield elasticity. A Spring Boot layer exposes REST endpoints, and a virtual-thread batch service prices bonds in bulk.

## 1. Overview & Tech Stack

- Java 21
- Spring Boot 3.3.5
- Maven
- big-math 2.3.2 (`BigDecimalMath.pow`)
- Jollyday 2.24.0 (offline bundled holiday calendars)
- HdrHistogram 2.2.2 (p50 / p95 / p99 latency)
- JUnit 5 (+ MockMvc)
- Docker (multi-stage: `maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre-alpine`)

## 2. Quickstart

**Build, run the automated audit and price 10,000 synthetic bonds (one command):**

```bash
docker build -t bond-pricing-engine . && docker run --rm bond-pricing-engine
```

The container defaults to `--benchmark`, runs headless (`WebApplicationType.NONE`), and exits `0` only if all invariant checks pass (otherwise `1`).

**Run the REST API server:**

```bash
docker run --rm -p 8080:8080 bond-pricing-engine --server.port=8080
```

**Run the tests locally:**

```bash
mvn clean test
```

## 3. Architecture & Numerical Guarantees

**Layering**
- The core engine (`ScheduleGenerator`, `BondPricingEngine` in `com.yubi.bondengine.engine`) is stateless and has no Spring annotations.
- Day-count conventions (`daycount`), date-rolling rules (`rolling`) and domain records (`domain`) are plain Java.
- The Spring Boot API layer (`api`, `service`) sits on top of the core.

**Precision**
- All calculations use `BigDecimal` at `MathContext.DECIMAL128`, with no `double` or `float`.
- Output is rounded once at the boundary: `scale = 8`, `RoundingMode.HALF_EVEN`.
- At that boundary, `clean = dirty - accrued`, so `clean + accrued == dirty` holds to 8 decimal places.

**Conventions**
- Day count: 30/360 US (no Feb EOM adjustment), ACT/360, ACT/365, ACT/ACT ISDA.
- Date rolling: Unadjusted, Following, Modified Following.
- Coupon frequencies: 1, 2 or 4.
- The schedule is generated backward from maturity using `k * (12 / frequency)` months, which prevents month-end drift. Past payments (`paymentDate <= T_settle^rolled`) are filtered out.

**Strict date separation**

| Quantity | Dates used |
|---|---|
| Coupon cash flow `CF_i = F * c * alpha(T_{i-1}^unadj, T_i^unadj)` | Unadjusted |
| Accrued interest `AI = F * c * alpha(T_prev^unadj, T_settle^rolled)` | Unadjusted `T_prev` → rolled `T_settle` (0 on coupon dates and for zero-coupon bonds) |
| Discount factor `DF_i = BigDecimalMath.pow(1 + y/f, -f * t_i)`, `t_i = alpha(T_settle^rolled, T_i^rolled)` | Rolled |

**Risk sensitivities**
- Modified duration and convexity use a central finite difference with `dy = 0.0001`.
- Yield elasticity is `Ep = -D_mod * y`, with `Ep = 0` when `y == 0`.

**Batch execution (`BatchPricingService`)**
- Runs on `Executors.newVirtualThreadPerTaskExecutor()`, bounded by `Semaphore(256)`.
- Results keep input order `0..N-1`.
- Each item has its own try/catch, so one invalid bond does not fail the batch.
- Batches are capped at 10,000 bonds.
- Latency percentiles come from HdrHistogram.
- The controller logs metadata only (no request bodies or per-bond values).

## 4. REST API Reference

| Method | Path | Description |
|---|---|---|
| POST | `/api/v1/bonds/price` | Prices a single bond |
| POST | `/api/v1/bonds/schedule` | Returns the generated cash-flow schedule for a single bond |
| POST | `/api/v1/bonds/batch-price` | Prices a list of bonds; returns ordered per-item results plus `p50Ms`, `p95Ms`, `p99Ms` and throughput/latency stats |

**Example request** (illustrative field names; the authoritative schema is `BondInputDto` / `BondRequest`):

```json
{
  "bonds": [
    {
      "faceValue": 100,
      "couponRate": 0.05,
      "yield": 0.05,
      "frequency": 2,
      "maturityDate": "2030-06-15",
      "settlementDate": "2026-06-15",
      "dayCount": "THIRTY_360",
      "rollingRule": "UNADJUSTED"
    }
  ]
}
```

The batch endpoint takes this wrapper (`BatchPricingRequest`). The single-bond endpoints take one bond object.

**Status behavior**

| Status | Condition |
|---|---|
| `200` | Success. In batch mode, invalid items are returned as per-item errors in `BatchItemResult` without failing the request. |
| `400` | `VALIDATION_ERROR` for invalid input |
| `413` | `BATCH_LIMIT_EXCEEDED` for batches over 10,000 bonds |

## 5. Verified Test Suite & Benchmark Results

**`mvn clean test`: 23/23 passing, 0 failures, 0 errors**

| Test class | Tests |
|---|---|
| `Stage1FoundationTest` | 10 |
| `Stage2PricingEngineTest` | 5 |
| `BondInvariantTest` | 5 |
| `Stage4BatchAndApiTest` | 3 |

**Docker `--benchmark` audit** (`docker run --rm bond-pricing-engine`, Spring Boot 3.3.5 on Java 21.0.13.1, `eclipse-temurin:21-jre-alpine`, boot time 3.014 s, no external network calls)

| # | Invariant | Result |
|---|---|---|
| 1 | 30/360 US & Modified Following rollback | PASS |
| 2 | Par-bond exactness (`100.00000000`) | PASS |
| 3 | Cash-flow & clean + accrued reconciliation | PASS |
| 4 | Zero-coupon closed-form parity | PASS |
| 5 | Price-yield strict monotonicity | PASS |
| 6 | Taylor shock accuracy (+1 bp / +100 bps) | PASS |

| Metric | Value |
|---|---|
| Bonds priced | 10,000 (succeeded: 10,000, failed: 0) |
| Total wall time | 18,359.386 ms (18.36 s) |
| Throughput | 544.7 bonds/sec |
| p50 latency | 15.767 ms |
| p95 latency | 59.007 ms |
| p99 latency | 99.967 ms |

## 6. Build & Dependency Notes

- `jollyday-jackson:2.24.0` depends on Jackson 3 (`tools.jackson.dataformat:jackson-dataformat-xml:3.2.4`), which requires `com.fasterxml.jackson.core:jackson-annotations:2.22`.
- Spring Boot 3.3.5's parent BOM downgrades `jackson-annotations` to `2.17.2`. That causes `JacksonConfigurationService` to fail to instantiate via `ServiceLoader` (`IllegalStateException: Cannot instantiate datasource instance because there is no implementations`).
- The `pom.xml` therefore pins `com.fasterxml.jackson.core:jackson-annotations:2.22`. It is binary backward-compatible with Jackson 2.17.2 and adds no extra libraries.
- Holiday calendars are bundled with Jollyday, so holiday resolution makes no network calls.
- Docker build timings: cold dependency resolution (`mvn dependency:go-offline -B`) took 235.1 s, and the total cold build was 286.8 s. The dependency layer is keyed on `pom.xml`, so source-only rebuilds reuse it (about 45 s).