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
import com.yubi.bondengine.rolling.DateRollingRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BondInvariantTest {

    private final BondPricingEngine engine = new BondPricingEngine();

    @Test
    void invariant1_exactThirty360RuleAndModifiedFollowingMonthEndRollback() {
        DayCountConvention thirty360 = DayCountConvention.of(DayCountConventionType.THIRTY_360);

        // D1=30 -> D1'=30; D2=31 && D1'==30 -> D2'=30 => 0 days (0/360)
        BigDecimal d30To31 = thirty360.yearFraction(
                LocalDate.of(2025, 1, 30),
                LocalDate.of(2025, 1, 31)
        );
        assertEquals(0, BigDecimal.ZERO.compareTo(d30To31),
                () -> "Expected 0/360 for 2025-01-30 to 2025-01-31, got " + d30To31);

        // D1=29 -> D1'=29; D2=31 && D1'!=30 -> D2'=31 => 2 days (2/360)
        BigDecimal d29To31 = thirty360.yearFraction(
                LocalDate.of(2025, 1, 29),
                LocalDate.of(2025, 1, 31)
        );
        BigDecimal expectedTwoDays = BigDecimal.valueOf(2)
                .divide(BigDecimal.valueOf(360), PrecisionContext.MC);
        assertEquals(0, expectedTwoDays.compareTo(d29To31),
                () -> "Expected 2/360 for 2025-01-29 to 2025-01-31, got " + d29To31);

        // ModifiedFollowing: Saturday 2026-01-31 rolls back to Friday 2026-01-30 (cannot cross into Feb)
        DateRollingRule modFollowing = DateRollingRule.of(RollingRuleType.MODIFIED_FOLLOWING);
        LocalDate rolled = modFollowing.roll(LocalDate.of(2026, 1, 31), "US");
        assertEquals(LocalDate.of(2026, 1, 30), rolled);
    }

    @Test
    void invariant2_exactParBondClean100AndZeroAccrued() {
        BondRequest parBond = new BondRequest(
                "INV-PAR-5Y",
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
                () -> "Expected cleanPrice 100.00000000, got " + result.cleanPrice());
        assertEquals(0, new BigDecimal("0.00000000").compareTo(result.accruedInterest()),
                () -> "Expected accruedInterest 0.00000000, got " + result.accruedInterest());
        assertEquals(0, new BigDecimal("100.00000000").compareTo(result.dirtyPrice()),
                () -> "Expected dirtyPrice 100.00000000, got " + result.dirtyPrice());
    }

    @Test
    void invariant3_cashFlowSumReconciliationAndCleanPlusAccruedEqualsDirty() {
        BondRequest midPeriodBond = new BondRequest(
                "INV-RECON-5Y",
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

        BigDecimal sumDiscountedCf = BigDecimal.ZERO;
        for (CashFlowPeriod period : result.schedule()) {
            sumDiscountedCf = sumDiscountedCf.add(period.presentValue(), PrecisionContext.MC);
        }
        BigDecimal roundedSum = PrecisionContext.roundOutput(sumDiscountedCf);

        assertEquals(0, roundedSum.compareTo(result.dirtyPrice()),
                () -> "sum(discountedCF)=" + roundedSum + " != dirtyPrice=" + result.dirtyPrice());
        assertEquals(0, result.cleanPrice().add(result.accruedInterest()).compareTo(result.dirtyPrice()),
                () -> "cleanPrice + accruedInterest != dirtyPrice");
        assertTrue(result.accruedInterest().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void invariant4_secondOrderTaylorShockCheck() {
        PricingResult base = engine.price(benchmarkBond("INV-TAYLOR-BASE", "0.05"));
        PricingResult shock1bp = engine.price(benchmarkBond("INV-TAYLOR-1BP", "0.0501"));
        PricingResult shock100bps = engine.price(benchmarkBond("INV-TAYLOR-100BP", "0.06"));

        assertTaylorRelativeError(base, shock1bp, new BigDecimal("0.0001"), new BigDecimal("0.000001"));
        assertTaylorRelativeError(base, shock100bps, new BigDecimal("0.0100"), new BigDecimal("0.001"));
    }

    @Test
    void invariant5_zeroCouponClosedFormParityAndStrictPriceYieldMonotonicity() {
        // Zero-coupon closed-form parity: P = F / (1 + y/f)^(f*t)
        LocalDate settle = LocalDate.of(2026, 1, 15);
        LocalDate maturity = LocalDate.of(2031, 1, 15);
        BigDecimal face = new BigDecimal("1000");
        BigDecimal yield = new BigDecimal("0.05");
        int freq = 2;

        BondRequest zeroCoupon = new BondRequest(
                "INV-ZERO-5Y",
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

        PricingResult zeroResult = engine.price(zeroCoupon);

        BigDecimal t = DayCountConvention.of(DayCountConventionType.ACTUAL_365)
                .yearFraction(settle, maturity);
        BigDecimal base = BigDecimal.ONE.add(
                yield.divide(BigDecimal.valueOf(freq), PrecisionContext.MC),
                PrecisionContext.MC
        );
        BigDecimal denom = BigDecimalMath.pow(
                base,
                BigDecimal.valueOf(freq).multiply(t, PrecisionContext.MC),
                PrecisionContext.MC
        );
        BigDecimal expectedZeroPrice = PrecisionContext.roundOutput(face.divide(denom, PrecisionContext.MC));

        assertEquals(0, expectedZeroPrice.compareTo(zeroResult.dirtyPrice()),
                () -> "Expected zero-coupon price " + expectedZeroPrice + ", got " + zeroResult.dirtyPrice());
        assertEquals(0, expectedZeroPrice.compareTo(zeroResult.cleanPrice()));
        assertEquals(0, BigDecimal.ZERO.compareTo(zeroResult.accruedInterest()));

        // Price-yield strict monotonicity: y1 < y2 < y3 => P(y1) > P(y2) > P(y3)
        PricingResult pLow = engine.price(benchmarkBond("INV-MONO-3", "0.03"));
        PricingResult pMid = engine.price(benchmarkBond("INV-MONO-5", "0.05"));
        PricingResult pHigh = engine.price(benchmarkBond("INV-MONO-7", "0.07"));

        assertTrue(pLow.dirtyPrice().compareTo(pMid.dirtyPrice()) > 0,
                "Expected strictly lower dirty price as yield rises from 3% to 5%");
        assertTrue(pMid.dirtyPrice().compareTo(pHigh.dirtyPrice()) > 0,
                "Expected strictly lower dirty price as yield rises from 5% to 7%");
        assertTrue(pLow.cleanPrice().compareTo(pMid.cleanPrice()) > 0);
        assertTrue(pMid.cleanPrice().compareTo(pHigh.cleanPrice()) > 0);
    }

    private void assertTaylorRelativeError(
            PricingResult base,
            PricingResult shocked,
            BigDecimal dy,
            BigDecimal maxRelativeTolerance
    ) {
        BigDecimal actualRelChange = shocked.dirtyPrice()
                .subtract(base.dirtyPrice(), PrecisionContext.MC)
                .divide(base.dirtyPrice(), PrecisionContext.MC);

        BigDecimal half = new BigDecimal("0.5");
        BigDecimal taylorRelChange = base.modifiedDuration().negate()
                .multiply(dy, PrecisionContext.MC)
                .add(
                        half.multiply(base.convexity(), PrecisionContext.MC)
                                .multiply(dy, PrecisionContext.MC)
                                .multiply(dy, PrecisionContext.MC),
                        PrecisionContext.MC
                );

        BigDecimal relError = actualRelChange.subtract(taylorRelChange, PrecisionContext.MC)
                .abs()
                .divide(actualRelChange.abs(), PrecisionContext.MC);

        assertTrue(relError.compareTo(maxRelativeTolerance) <= 0,
                () -> "Taylor relative error " + relError + " exceeded " + maxRelativeTolerance);
    }

    private BondRequest benchmarkBond(String id, String ytm) {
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