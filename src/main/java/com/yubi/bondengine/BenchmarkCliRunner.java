package com.yubi.bondengine;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.api.BondInputDto;
import com.yubi.bondengine.daycount.DayCountConvention;
import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.CashFlowPeriod;
import com.yubi.bondengine.domain.DayCountConventionType;
import com.yubi.bondengine.domain.PricingResult;
import com.yubi.bondengine.domain.RollingRuleType;
import com.yubi.bondengine.engine.BondPricingEngine;
import com.yubi.bondengine.math.PrecisionContext;
import com.yubi.bondengine.rolling.DateRollingRule;
import com.yubi.bondengine.service.BatchPricingResponse;
import com.yubi.bondengine.service.BatchPricingService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class BenchmarkCliRunner implements CommandLineRunner {

    private static final int PORTFOLIO_SIZE = 10_000;

    private final BondPricingEngine pricingEngine;
    private final BatchPricingService batchPricingService;
    private final ApplicationContext context;

    public BenchmarkCliRunner(
            BondPricingEngine pricingEngine,
            BatchPricingService batchPricingService,
            ApplicationContext context
    ) {
        this.pricingEngine = pricingEngine;
        this.batchPricingService = batchPricingService;
        this.context = context;
    }

    @Override
    public void run(String... args) {
        boolean benchmarkMode = Arrays.stream(args).anyMatch("--benchmark"::equals);
        if (!benchmarkMode) {
            return;
        }

        Map<String, Boolean> invariants = runInvariants();
        boolean allInvariantsPassed = invariants.values().stream().allMatch(Boolean::booleanValue);

        List<BondInputDto> portfolio = buildSyntheticPortfolio(PORTFOLIO_SIZE);
        BatchPricingResponse batchResponse = batchPricingService.priceBatch(portfolio);
        boolean batchPassed = (batchResponse.successCount() == PORTFOLIO_SIZE
                && batchResponse.failureCount() == 0);

        printAuditReport(invariants, batchResponse);

        int exitCode = (allInvariantsPassed && batchPassed) ? 0 : 1;
        int springExit = SpringApplication.exit(context, () -> exitCode);
        System.exit(springExit);
    }

    private Map<String, Boolean> runInvariants() {
        Map<String, Boolean> results = new LinkedHashMap<>();
        results.put("1. 30/360 US & ModifiedFollowing Rollback", checkDayCountAndRolling());
        results.put("2. Par-Bond Exactness (100.00000000)", checkParBond());
        results.put("3. Cash-Flow & Clean+Accrued Reconciliation", checkReconciliation());
        results.put("4. Zero-Coupon Closed-Form Parity", checkZeroCoupon());
        results.put("5. Price-Yield Strict Monotonicity", checkMonotonicity());
        results.put("6. Taylor Shock Accuracy (+1bp / +100bps)", checkTaylorShock());
        return results;
    }

    private boolean checkDayCountAndRolling() {
        DayCountConvention dc = DayCountConvention.of(DayCountConventionType.THIRTY_360);
        boolean d30to31 = dc.yearFraction(LocalDate.of(2025, 1, 30), LocalDate.of(2025, 1, 31))
                .compareTo(BigDecimal.ZERO) == 0;
        BigDecimal twoOver360 = BigDecimal.valueOf(2).divide(BigDecimal.valueOf(360), PrecisionContext.MC);
        boolean d29to31 = dc.yearFraction(LocalDate.of(2025, 1, 29), LocalDate.of(2025, 1, 31))
                .compareTo(twoOver360) == 0;
        LocalDate rolled = DateRollingRule.of(RollingRuleType.MODIFIED_FOLLOWING)
                .roll(LocalDate.of(2026, 1, 31), "US");
        return d30to31 && d29to31 && rolled.equals(LocalDate.of(2026, 1, 30));
    }

    private boolean checkParBond() {
        PricingResult r = pricingEngine.price(new BondRequest(
                "AUDIT-PAR", new BigDecimal("100"), new BigDecimal("0.06"), 2, new BigDecimal("0.06"),
                LocalDate.of(2026, 6, 15), LocalDate.of(2031, 6, 15),
                DayCountConventionType.THIRTY_360, RollingRuleType.UNADJUSTED, "US"));
        return r.cleanPrice().compareTo(new BigDecimal("100.00000000")) == 0
                && r.accruedInterest().compareTo(BigDecimal.ZERO) == 0;
    }

    private boolean checkReconciliation() {
        PricingResult r = pricingEngine.price(new BondRequest(
                "AUDIT-RECON", new BigDecimal("1000"), new BigDecimal("0.055"), 2, new BigDecimal("0.048"),
                LocalDate.of(2026, 8, 20), LocalDate.of(2031, 6, 15),
                DayCountConventionType.ACTUAL_ACTUAL_ISDA, RollingRuleType.MODIFIED_FOLLOWING, "US"));
        BigDecimal sumPv = BigDecimal.ZERO;
        for (CashFlowPeriod cf : r.schedule()) {
            sumPv = sumPv.add(cf.presentValue(), PrecisionContext.MC);
        }
        return PrecisionContext.roundOutput(sumPv).compareTo(r.dirtyPrice()) == 0
                && r.cleanPrice().add(r.accruedInterest()).compareTo(r.dirtyPrice()) == 0;
    }

    private boolean checkZeroCoupon() {
        LocalDate settle = LocalDate.of(2026, 1, 15);
        LocalDate maturity = LocalDate.of(2031, 1, 15);
        BigDecimal face = new BigDecimal("1000");
        BigDecimal y = new BigDecimal("0.05");
        int f = 2;
        PricingResult r = pricingEngine.price(new BondRequest(
                "AUDIT-ZERO", face, BigDecimal.ZERO, f, y, settle, maturity,
                DayCountConventionType.ACTUAL_365, RollingRuleType.UNADJUSTED, "US"));
        BigDecimal t = DayCountConvention.of(DayCountConventionType.ACTUAL_365).yearFraction(settle, maturity);
        BigDecimal base = BigDecimal.ONE.add(y.divide(BigDecimal.valueOf(f), PrecisionContext.MC), PrecisionContext.MC);
        BigDecimal denom = BigDecimalMath.pow(base, BigDecimal.valueOf(f).multiply(t, PrecisionContext.MC), PrecisionContext.MC);
        BigDecimal expected = PrecisionContext.roundOutput(face.divide(denom, PrecisionContext.MC));
        return expected.compareTo(r.dirtyPrice()) == 0 && r.accruedInterest().compareTo(BigDecimal.ZERO) == 0;
    }

    private boolean checkMonotonicity() {
        PricingResult p3 = pricingEngine.price(sample("AUDIT-M3", "0.03"));
        PricingResult p5 = pricingEngine.price(sample("AUDIT-M5", "0.05"));
        PricingResult p7 = pricingEngine.price(sample("AUDIT-M7", "0.07"));
        return p3.dirtyPrice().compareTo(p5.dirtyPrice()) > 0
                && p5.dirtyPrice().compareTo(p7.dirtyPrice()) > 0;
    }

    private boolean checkTaylorShock() {
        PricingResult base = pricingEngine.price(sample("AUDIT-TB", "0.05"));
        PricingResult p1bp = pricingEngine.price(sample("AUDIT-T1", "0.0501"));
        PricingResult p100bp = pricingEngine.price(sample("AUDIT-T100", "0.06"));
        return taylorWithin(base, p1bp, new BigDecimal("0.0001"), new BigDecimal("0.000001"))
                && taylorWithin(base, p100bp, new BigDecimal("0.0100"), new BigDecimal("0.001"));
    }

    private boolean taylorWithin(PricingResult base, PricingResult shocked, BigDecimal dy, BigDecimal tol) {
        BigDecimal actualRel = shocked.dirtyPrice().subtract(base.dirtyPrice(), PrecisionContext.MC)
                .divide(base.dirtyPrice(), PrecisionContext.MC);
        BigDecimal taylorRel = base.modifiedDuration().negate().multiply(dy, PrecisionContext.MC)
                .add(new BigDecimal("0.5").multiply(base.convexity(), PrecisionContext.MC)
                        .multiply(dy, PrecisionContext.MC).multiply(dy, PrecisionContext.MC), PrecisionContext.MC);
        BigDecimal relErr = actualRel.subtract(taylorRel, PrecisionContext.MC).abs()
                .divide(actualRel.abs(), PrecisionContext.MC);
        return relErr.compareTo(tol) <= 0;
    }

    private BondRequest sample(String id, String ytm) {
        return new BondRequest(
                id, new BigDecimal("100"), new BigDecimal("0.05"), 2, new BigDecimal(ytm),
                LocalDate.of(2026, 3, 15), LocalDate.of(2031, 3, 15),
                DayCountConventionType.THIRTY_360, RollingRuleType.UNADJUSTED, "US");
    }

    private List<BondInputDto> buildSyntheticPortfolio(int count) {
        DayCountConventionType[] conventions = DayCountConventionType.values();
        RollingRuleType[] rules = RollingRuleType.values();
        int[] frequencies = {1, 2, 4};

        List<BondInputDto> list = new ArrayList<>(count);
        LocalDate baseSettle = LocalDate.of(2026, 6, 15);

        for (int i = 0; i < count; i++) {
            BigDecimal face = (i % 2 == 0) ? new BigDecimal("100") : new BigDecimal("1000");
            BigDecimal coupon = BigDecimal.valueOf(200 + (i % 600)).divide(BigDecimal.valueOf(10_000));
            BigDecimal yield = BigDecimal.valueOf(250 + ((i * 7) % 550)).divide(BigDecimal.valueOf(10_000));
            int freq = frequencies[i % frequencies.length];
            int years = 2 + (i % 10);
            LocalDate settle = baseSettle.plusDays(i % 25);
            LocalDate maturity = baseSettle.plusYears(years);

            list.add(new BondInputDto(
                    "SYN-" + String.format("%05d", i),
                    face,
                    coupon,
                    freq,
                    yield,
                    settle,
                    maturity,
                    conventions[i % conventions.length].name(),
                    rules[i % rules.length].name(),
                    "US"
            ));
        }
        return list;
    }

    private void printAuditReport(Map<String, Boolean> invariants, BatchPricingResponse batch) {
        BigDecimal seconds = batch.totalDurationMs()
                .divide(BigDecimal.valueOf(1000), 6, RoundingMode.HALF_EVEN);
        BigDecimal throughput = (seconds.compareTo(BigDecimal.ZERO) > 0)
                ? BigDecimal.valueOf(batch.totalCount()).divide(seconds, 1, RoundingMode.HALF_EVEN)
                : BigDecimal.ZERO;

        System.out.println();
        System.out.println("+----------------------------------------------------+--------+");
        System.out.println("| HIGH-PRECISION BOND PRICING ENGINE — AUDIT REPORT  | STATUS |");
        System.out.println("+----------------------------------------------------+--------+");
        for (Map.Entry<String, Boolean> entry : invariants.entrySet()) {
            System.out.printf("| %-50s | %-6s |%n", entry.getKey(), entry.getValue() ? "PASS" : "FAIL");
        }
        System.out.println("+----------------------------------------------------+--------+");
        System.out.println("| 10,000-BOND SYNTHETIC PORTFOLIO BENCHMARK          | VALUE  |");
        System.out.println("+----------------------------------------------------+--------+");
        System.out.printf("| %-50s | %6d |%n", "Total Bonds Priced", batch.totalCount());
        System.out.printf("| %-50s | %6d |%n", "Succeeded", batch.successCount());
        System.out.printf("| %-50s | %6d |%n", "Failed", batch.failureCount());
        System.out.printf("| %-50s | %6s |%n", "Total Wall Time (ms)", batch.totalDurationMs());
        System.out.printf("| %-50s | %6s |%n", "Throughput (bonds/sec)", throughput);
        System.out.printf("| %-50s | %6s |%n", "Per-Bond Latency p50 (ms)", batch.p50LatencyMs());
        System.out.printf("| %-50s | %6s |%n", "Per-Bond Latency p95 (ms)", batch.p95LatencyMs());
        System.out.printf("| %-50s | %6s |%n", "Per-Bond Latency p99 (ms)", batch.p99LatencyMs());
        System.out.println("+----------------------------------------------------+--------+");
        System.out.println();
    }
}