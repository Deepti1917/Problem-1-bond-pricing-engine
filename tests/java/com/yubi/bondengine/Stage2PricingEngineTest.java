package com.yubi.bondengine;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.daycount.DayCountConvention;
import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.CashFlowPeriod;
import com.yubi.bondengine.domain.DayCountConventionType;
import com.yubi.bondengine.domain.PricingResult;
import com.yubi.bondengine.domain.RollingRuleType;
import com.yubi.bondengine.engine.BondPricingEngine;
import com.yubi.bondengine.math.PrecisionContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Stage2PricingEngineTest {

    private final BondPricingEngine engine = new BondPricingEngine();

    @Test
    void invariant1_parBondPricesAtExact100WithZeroAccrued() {
        BondRequest parBond = new BondRequest(
                "PAR-5Y",
                new BigDecimal("100"),
                new BigDecimal("0.06"),
                2,
                new BigDecimal("0.06"),
                LocalDate.of(2026, 6, 15),
                LocalDate.of(2031, 6, 15),
                DayCountConventionType.THIRTY_360,
                RollingRuleType.UNADJUSTED,
                "US"
        );

        PricingResult result = engine.price(parBond);

        assertEquals(0, new BigDecimal("100.00000000").compareTo(result.cleanPrice()),
                () -> "Expected clean price 100.00000000, got " + result.cleanPrice());
        assertEquals(0, new BigDecimal("0.00000000").compareTo(result.accruedInterest()),
                () -> "Expected accrued 0.00000000, got " + result.accruedInterest());
        assertEquals(0, new BigDecimal("100.00000000").compareTo(result.dirtyPrice()));
        assertEquals(10, result.schedule().size());
    }

    @Test
    void invariant2_reconciliationOfDiscountedCashFlowsAndCleanPlusAccrued() {
        BondRequest midPeriodBond = new BondRequest(
                "RECON-5Y",
                new BigDecimal("1000"),
                new BigDecimal("0.055"),
                2,
                new BigDecimal("0.048"),
                LocalDate.of(2026, 8, 20),
                LocalDate.of(2031, 6, 15),
                DayCountConventionType.ACTUAL_ACTUAL_ISDA,
                RollingRuleType.MODIFIED_FOLLOWING,
                "US"
        );

        PricingResult result = engine.price(midPeriodBond);

        BigDecimal sumPv = BigDecimal.ZERO;
        for (CashFlowPeriod cf : result.schedule()) {
            sumPv = sumPv.add(cf.presentValue(), PrecisionContext.MC);
        }
        BigDecimal roundedSumPv = PrecisionContext.roundOutput(sumPv);

        assertEquals(0, roundedSumPv.compareTo(result.dirtyPrice()),
                () -> "Sum of discounted CFs " + roundedSumPv + " != dirty " + result.dirtyPrice());
        assertEquals(0, result.cleanPrice().add(result.accruedInterest()).compareTo(result.dirtyPrice()),
                () -> "Clean + Accrued != Dirty");
        assertTrue(result.accruedInterest().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void invariant3_zeroCouponClosedFormFormula() {
        LocalDate settle = LocalDate.of(2026, 1, 15);
        LocalDate maturity = LocalDate.of(2031, 1, 15);
        BigDecimal face = new BigDecimal("1000");
        BigDecimal yield = new BigDecimal("0.05");
        int freq = 2;

        BondRequest zeroCoupon = new BondRequest(
                "ZERO-5Y",
                face,
                BigDecimal.ZERO,
                freq,
                yield,
                settle,
                maturity,
                DayCountConventionType.ACTUAL_365,
                RollingRuleType.UNADJUSTED,
                "US"
        );

        PricingResult result = engine.price(zeroCoupon);

        BigDecimal t = DayCountConvention.of(DayCountConventionType.ACTUAL_365).yearFraction(settle, maturity);
        BigDecimal base = BigDecimal.ONE.add(yield.divide(BigDecimal.valueOf(freq), PrecisionContext.MC), PrecisionContext.MC);
        BigDecimal denom = BigDecimalMath.pow(base, BigDecimal.valueOf(freq).multiply(t, PrecisionContext.MC), PrecisionContext.MC);
        BigDecimal expected = PrecisionContext.roundOutput(face.divide(denom, PrecisionContext.MC));

        assertEquals(0, expected.compareTo(result.dirtyPrice()),
                () -> "Expected " + expected + " but got " + result.dirtyPrice());
        assertEquals(0, expected.compareTo(result.cleanPrice()));
        assertEquals(0, BigDecimal.ZERO.compareTo(result.accruedInterest()));
    }

    @Test
    void invariant4_monotonicityHigherYieldGivesStrictlyLowerPrice() {
        PricingResult lowYield = engine.price(sampleBond("MONO-3", "0.03"));
        PricingResult midYield = engine.price(sampleBond("MONO-5", "0.05"));
        PricingResult highYield = engine.price(sampleBond("MONO-7", "0.07"));

        assertTrue(lowYield.dirtyPrice().compareTo(midYield.dirtyPrice()) > 0);
        assertTrue(midYield.dirtyPrice().compareTo(highYield.dirtyPrice()) > 0);
    }

    @Test
    void sensitivities_zeroYieldElasticityAndTaylorApproximationTolerance() {
        // y == 0 => Ep == 0
        PricingResult zeroY = engine.price(sampleBond("ZERO-Y", "0.00"));
        assertEquals(0, BigDecimal.ZERO.compareTo(zeroY.yieldElasticity()));

        // Taylor check at +10 bps (tol 1e-6) and +100 bps (tol 1e-3 relative)
        PricingResult base = engine.price(sampleBond("TAYLOR-BASE", "0.05"));
        PricingResult up10bps = engine.price(sampleBond("TAYLOR-10BP", "0.0510"));
        PricingResult up100bps = engine.price(sampleBond("TAYLOR-100BP", "0.06"));

        assertTaylorWithinTolerance(base, up10bps, new BigDecimal("0.0010"), new BigDecimal("0.000001"));
        assertTaylorWithinTolerance(base, up100bps, new BigDecimal("0.0100"), new BigDecimal("0.001"));
    }

    private void assertTaylorWithinTolerance(
            PricingResult base,
            PricingResult shocked,
            BigDecimal dy,
            BigDecimal tolerance
    ) {
        BigDecimal actualRelChange = shocked.dirtyPrice()
                .subtract(base.dirtyPrice(), PrecisionContext.MC)
                .divide(base.dirtyPrice(), PrecisionContext.MC);

        BigDecimal half = new BigDecimal("0.5");
        BigDecimal taylorRelChange = base.modifiedDuration().negate().multiply(dy, PrecisionContext.MC)
                .add(half.multiply(base.convexity(), PrecisionContext.MC)
                        .multiply(dy, PrecisionContext.MC)
                        .multiply(dy, PrecisionContext.MC), PrecisionContext.MC);

        BigDecimal diff = actualRelChange.subtract(taylorRelChange, PrecisionContext.MC).abs();
        assertTrue(diff.compareTo(tolerance) <= 0,
                () -> "Taylor diff " + diff + " exceeded tolerance " + tolerance);
    }

    private BondRequest sampleBond(String id, String ytm) {
        return new BondRequest(
                id,
                new BigDecimal("100"),
                new BigDecimal("0.05"),
                2,
                new BigDecimal(ytm),
                LocalDate.of(2026, 3, 15),
                LocalDate.of(2031, 3, 15),
                DayCountConventionType.THIRTY_360,
                RollingRuleType.UNADJUSTED,
                "US"
        );
    }
}