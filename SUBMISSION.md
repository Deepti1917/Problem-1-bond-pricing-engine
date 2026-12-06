# Problem 1 – High-Precision Bond Pricing Engine

**Candidate Name:** Deepti Srivastava

**Institution & Roll Identifier:** Vellore Institute of Technology | 23BCE11425

**GitHub Repository Link:** https://github.com/Deepti1917/Problem-1-bond-pricing-engine

**Target Commit Hash:** bd2cf38dcd25c385965689174a404c5191629e62

## 1. Problem Definition
- Build a deterministic, high-throughput bond pricing engine that handles term-sheet conventions, day-count fractions, cash-flow schedules, business-day rolling and price elasticity.
- Outputs per bond: clean price, dirty price, accrued interest, modified duration, convexity, yield elasticity.

## 2. Solution Approach with Use Case
**User flow (e.g., a trading desk pricing a book of bonds):**
1. Submit a bond (coupon, frequency, maturity, settlement, yield, day-count, rolling rule) to `POST /api/v1/bonds/price`.
2. Submit up to 10,000 bonds to `/batch-price`; results return in input order, with per-item errors.
3. Run the Docker image to audit all invariants and benchmark 10,000 bonds in one command.

**Trade-offs:**
- `BigDecimal` over `double`: exact decimal results and determinism, at the cost of speed.
- Stateless engine with no Spring annotations: easy to unit test and safe to share across threads.
- Virtual threads over a platform thread pool: simple per-bond isolation and cheap concurrency.

## 3. User Interface Design
N/A. REST API and CLI only (no UI was built).

## 4. System Architecture & Technical Approach
**Formulation:**
- Dirty price = sum of CF_i × DF(t_i), with DF from `BigDecimalMath.pow`. Clean = dirty − accrued.
- Modified duration and convexity use a central finite difference (dy = 0.0001). Yield elasticity Ep = −D_mod × y (Ep = 0 when y = 0).

**Date separation:**
- Coupon cash flows use unadjusted dates.
- Accrued runs from unadjusted T_prev to rolled T_settle (0 on coupon dates and for zero-coupon bonds).
- Discounting uses rolled dates.
- The schedule is generated backward from maturity at k × (12/frequency) months, which prevents month-end drift.

**Components:**
- Day counts: 30/360 US, ACT/360, ACT/365, ACT/ACT ISDA. Rolling: Unadjusted, Following, Modified Following.
- `ScheduleGenerator` and `BondPricingEngine`. `BatchPricingService` runs on `Executors.newVirtualThreadPerTaskExecutor()` bounded by `Semaphore(256)`.
- Stack: Java 21, Spring Boot 3.3.5, big-math 2.3.2, Jollyday 2.24.0 (offline holiday calendars), HdrHistogram 2.2.2.

## 5. Invariants, Concurrency & Edge Conditions
**Invariants:**
- All math uses `BigDecimal` at `DECIMAL128`; no `double` or `float`.
- Output is rounded once, at the boundary (scale 8, HALF_EVEN).
- clean + accrued == dirty to 8 decimal places.
- Batch results keep input order 0..N−1; each item has its own try/catch, so one bad bond cannot fail the batch; batches are capped at 10,000.

**Tested edge cases (23/23 JUnit tests pass):**
- 30/360 US month-end rules and Modified Following rollback.
- Par-bond exactness (100.00000000).
- Zero-coupon closed-form parity; accrued = 0 on coupon dates.
- Price-yield strict monotonicity.
- Taylor shock accuracy (+1 bp / +100 bps).
- API errors: 400, 413 (batch limit), per-item errors in batch mode.

## 6. Empirical Benchmarks & Performance Metrics
Docker `--benchmark`: 6/6 audit invariants PASS. 10,000 bonds: 10,000 succeeded, 0 failed.

| Metric | Value |
|---|---|
| Wall time | 18,359.386 ms |
| Throughput | 544.7 bonds/sec |
| p50 / p95 / p99 | 15.767 / 59.007 / 99.967 ms |
| App boot | 3.014 s |

- Latency percentiles come from HdrHistogram.
- Run inside the Docker image (`maven:3.9-eclipse-temurin-21` build, `eclipse-temurin:21-jre-alpine` runtime) on synthetic generated bonds.
- Hardware: AMD Ryzen 5 5500U (2.10 GHz), 8 GB RAM (7.33 GB usable), Windows 11 Home 25H2 (build 26200.9974), x64.

## 7. Trade-Off Analysis & Scalability Limits
**Trade-offs:**
- Exact `BigDecimal` math costs throughput versus `double`.
- Central differences cost extra repricings per bond versus closed-form derivatives.

**At 10× scale (100,000 bonds; not yet profiled, so these are hypotheses):**
- CPU-bound `BigDecimalMath.pow` discounting, repeated by the finite-difference repricings, likely dominates.
- Batch results are held in memory, and the 10,000 cap forces chunking.
- Remediation: analytic duration/convexity, cached discount factors per schedule, chunked or streamed batches, and horizontal scale-out behind a queue.

## 8. AI Assistance Audit Log
- **AI Tools Used:** Gemini (Neon), Claude, VS Code, NotebookLM, GitHub.
- **Bug 1 – 30/360 US Non-EOM Mismatch:** An AI-assisted test asserted `30/360` for `2025-01-31` to `2025-03-01`, and a prompt claimed `D1=30, D2=31` gives `1/360`. Per the two-step rule (`D1'=min(31,30)=30`, `D2'=30` iff `D2==31 && D1'==30`), those yield `31/360` and `0/360`. Fixed the test fixtures, keeping `Thirty360Convention` intact.
- **Bug 2 – Jollyday `ServiceLoader` Failure:** `HolidayManager.getInstance` threw `IllegalStateException` (`JacksonConfigurationService`). Initial AI fix added XML/JAXB dependencies without effect. Inspecting `jollyday-jackson-2.24.0` POM showed it needs `jackson-annotations:2.22`, downgraded to `2.17.2` by Spring Boot's BOM. Pinned `jackson-annotations:2.22` in `pom.xml`.