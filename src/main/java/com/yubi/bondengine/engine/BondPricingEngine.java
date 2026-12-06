package com.yubi.bondengine.engine;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.daycount.DayCountConvention;
import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.CashFlowPeriod;
import com.yubi.bondengine.domain.PricingResult;
import com.yubi.bondengine.math.PrecisionContext;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class BondPricingEngine {

    private static final BigDecimal SHOCK_DY = new BigDecimal("0.0001");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private final ScheduleGenerator scheduleGenerator;

    public BondPricingEngine() {
        this(new ScheduleGenerator());
    }

    public BondPricingEngine(ScheduleGenerator scheduleGenerator) {
        this.scheduleGenerator = Objects.requireNonNull(scheduleGenerator, "scheduleGenerator must not be null");
    }

    public PricingResult price(BondRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        ScheduleGenerator.BondSchedule schedule = scheduleGenerator.generate(request);
        DayCountConvention dayCount = DayCountConvention.of(request.dayCountConvention());

        BigDecimal yield = request.yieldToMaturity();
        BigDecimal freq = BigDecimal.valueOf(request.frequency());

        // Discount base schedule at y
        List<CashFlowPeriod> cashFlows = discountSchedule(schedule.periods(), yield, freq);
        BigDecimal dirtyRaw = BigDecimal.ZERO;
        for (CashFlowPeriod cf : cashFlows) {
            dirtyRaw = dirtyRaw.add(cf.presentValue(), PrecisionContext.MC);
        }

        // Accrued Interest: F * c * alpha(T_prev^unadj, T_settle^rolled); 0 on a coupon date
        BigDecimal accruedRaw = computeAccruedInterest(request, schedule, dayCount);

        // Central finite-difference sensitivities at y +/- dy (dy = 1 bp = 0.0001)
        BigDecimal yieldUp = yield.add(SHOCK_DY, PrecisionContext.MC);
        BigDecimal yieldDown = yield.subtract(SHOCK_DY, PrecisionContext.MC);

        BigDecimal dirtyUp = computeDirtyPrice(schedule.periods(), yieldUp, freq);
        BigDecimal dirtyDown = computeDirtyPrice(schedule.periods(), yieldDown, freq);

        // Modified Duration = [P(y - dy) - P(y + dy)] / (2 * P(y) * dy)
        BigDecimal modDurationRaw = dirtyDown.subtract(dirtyUp, PrecisionContext.MC)
                .divide(
                        TWO.multiply(dirtyRaw, PrecisionContext.MC).multiply(SHOCK_DY, PrecisionContext.MC),
                        PrecisionContext.MC
                );

        // Convexity = [P(y + dy) + P(y - dy) - 2 * P(y)] / (P(y) * dy^2)
        BigDecimal dySquared = SHOCK_DY.multiply(SHOCK_DY, PrecisionContext.MC);
        BigDecimal convexityNumerator = dirtyUp.add(dirtyDown, PrecisionContext.MC)
                .subtract(TWO.multiply(dirtyRaw, PrecisionContext.MC), PrecisionContext.MC);
        BigDecimal convexityRaw = convexityNumerator.divide(
                dirtyRaw.multiply(dySquared, PrecisionContext.MC),
                PrecisionContext.MC
        );

        // Yield Elasticity: Ep = (y == 0) ? 0 : -D_mod * y
        BigDecimal elasticityRaw = (yield.compareTo(BigDecimal.ZERO) == 0)
                ? BigDecimal.ZERO
                : modDurationRaw.negate().multiply(yield, PrecisionContext.MC);

        // Round once at output boundary to scale 8, HALF_EVEN
        BigDecimal dirtyOut = PrecisionContext.roundOutput(dirtyRaw);
        BigDecimal accruedOut = PrecisionContext.roundOutput(accruedRaw);
        BigDecimal cleanOut = dirtyOut.subtract(accruedOut);

        return new PricingResult(
                request.bondId(),
                dirtyOut,
                cleanOut,
                accruedOut,
                PrecisionContext.roundOutput(modDurationRaw),
                PrecisionContext.roundOutput(convexityRaw),
                PrecisionContext.roundOutput(elasticityRaw),
                cashFlows
        );
    }

    public List<CashFlowPeriod> generateSchedule(BondRequest request) {
        return price(request).schedule();
    }

    private BigDecimal computeAccruedInterest(
            BondRequest request,
            ScheduleGenerator.BondSchedule schedule,
            DayCountConvention dayCount
    ) {
        if (schedule.settlesOnCouponDate() || request.couponRate().compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal accrualFraction = dayCount.yearFraction(
                schedule.previousUnadjustedCouponDate(),
                schedule.rolledSettlementDate()
        );
        return request.faceValue()
                .multiply(request.couponRate(), PrecisionContext.MC)
                .multiply(accrualFraction, PrecisionContext.MC);
    }

    private List<CashFlowPeriod> discountSchedule(
            List<ScheduleGenerator.ScheduledPeriod> periods,
            BigDecimal yield,
            BigDecimal freq
    ) {
        BigDecimal base = validatePeriodicBase(yield, freq);
        List<CashFlowPeriod> result = new ArrayList<>(periods.size());
        for (ScheduleGenerator.ScheduledPeriod p : periods) {
            BigDecimal df = discountFactor(base, freq, p.timeToPayment());
            BigDecimal pv = p.totalCashFlow().multiply(df, PrecisionContext.MC);
            result.add(new CashFlowPeriod(
                    p.periodIndex(),
                    p.unadjustedStartDate(),
                    p.unadjustedEndDate(),
                    p.paymentDate(),
                    p.accrualFraction(),
                    p.timeToPayment(),
                    p.couponAmount(),
                    p.principalAmount(),
                    p.totalCashFlow(),
                    df,
                    pv
            ));
        }
        return result;
    }

    private BigDecimal computeDirtyPrice(
            List<ScheduleGenerator.ScheduledPeriod> periods,
            BigDecimal yield,
            BigDecimal freq
    ) {
        BigDecimal base = validatePeriodicBase(yield, freq);
        BigDecimal dirty = BigDecimal.ZERO;
        for (ScheduleGenerator.ScheduledPeriod p : periods) {
            BigDecimal df = discountFactor(base, freq, p.timeToPayment());
            dirty = dirty.add(p.totalCashFlow().multiply(df, PrecisionContext.MC), PrecisionContext.MC);
        }
        return dirty;
    }

    private BigDecimal validatePeriodicBase(BigDecimal yield, BigDecimal freq) {
        BigDecimal base = BigDecimal.ONE.add(yield.divide(freq, PrecisionContext.MC), PrecisionContext.MC);
        if (base.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Periodic discount base (1 + y/f) must be strictly positive");
        }
        return base;
    }

    private BigDecimal discountFactor(BigDecimal base, BigDecimal freq, BigDecimal timeToPayment) {
        if (base.compareTo(BigDecimal.ONE) == 0 || timeToPayment.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ONE;
        }
        BigDecimal exponent = freq.multiply(timeToPayment, PrecisionContext.MC).negate();
        return BigDecimalMath.pow(base, exponent, PrecisionContext.MC);
    }
}