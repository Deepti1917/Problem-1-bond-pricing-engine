package com.yubi.bondengine.engine;

import com.yubi.bondengine.daycount.DayCountConvention;
import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.math.PrecisionContext;
import com.yubi.bondengine.rolling.DateRollingRule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class ScheduleGenerator {

    public record ScheduledPeriod(
            int periodIndex,
            LocalDate unadjustedStartDate,
            LocalDate unadjustedEndDate,
            LocalDate paymentDate,
            BigDecimal accrualFraction,
            BigDecimal timeToPayment,
            BigDecimal couponAmount,
            BigDecimal principalAmount,
            BigDecimal totalCashFlow
    ) {
    }

    public record BondSchedule(
            LocalDate rolledSettlementDate,
            LocalDate previousUnadjustedCouponDate,
            boolean settlesOnCouponDate,
            List<ScheduledPeriod> periods
    ) {
        public BondSchedule {
            periods = List.copyOf(periods);
        }
    }

    public BondSchedule generate(BondRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        DateRollingRule rollingRule = DateRollingRule.of(request.rollingRule());
        DayCountConvention dayCount = DayCountConvention.of(request.dayCountConvention());
        String calendar = request.holidayCalendar();

        LocalDate rolledSettlement = rollingRule.roll(request.settlementDate(), calendar);
        int monthsPerPeriod = 12 / request.frequency();

        // Step backward from maturity using k * monthsPerPeriod to avoid month-end drift
        List<LocalDate> backwardDates = new ArrayList<>();
        int step = 0;
        while (true) {
            LocalDate unadjDate = request.maturityDate().minusMonths((long) step * monthsPerPeriod);
            backwardDates.add(unadjDate);
            LocalDate rolledDate = rollingRule.roll(unadjDate, calendar);
            if (!unadjDate.isAfter(request.settlementDate()) && !rolledDate.isAfter(rolledSettlement)) {
                break;
            }
            step++;
        }

        Collections.reverse(backwardDates);

        List<ScheduledPeriod> remainingPeriods = new ArrayList<>();
        LocalDate previousUnadjCouponDate = null;
        boolean settlesOnCouponDate = false;

        int totalIntervals = backwardDates.size() - 1;
        int periodIndex = 1;

        for (int i = 0; i < totalIntervals; i++) {
            LocalDate unadjStart = backwardDates.get(i);
            LocalDate unadjEnd = backwardDates.get(i + 1);
            LocalDate paymentDate = rollingRule.roll(unadjEnd, calendar);

            // Filter out past payments (paymentDate <= T_settle^rolled)
            if (!paymentDate.isAfter(rolledSettlement)) {
                continue;
            }

            if (previousUnadjCouponDate == null) {
                previousUnadjCouponDate = unadjStart;
                LocalDate rolledPrev = rollingRule.roll(unadjStart, calendar);
                settlesOnCouponDate = rolledSettlement.equals(unadjStart)
                        || rolledSettlement.equals(rolledPrev);
            }

            boolean isFinalPeriod = (i == totalIntervals - 1);

            // Strict date separation:
            // CF_i uses UNADJUSTED period dates [T_{i-1}^unadj, T_i^unadj]
            BigDecimal accrualFraction = dayCount.yearFraction(unadjStart, unadjEnd);
            BigDecimal couponAmount = request.faceValue()
                    .multiply(request.couponRate(), PrecisionContext.MC)
                    .multiply(accrualFraction, PrecisionContext.MC);
            BigDecimal principalAmount = isFinalPeriod ? request.faceValue() : BigDecimal.ZERO;
            BigDecimal totalCashFlow = couponAmount.add(principalAmount, PrecisionContext.MC);

            // Discounting time t_i uses ROLLED dates [T_settle^rolled, T_i^rolled]
            BigDecimal timeToPayment = dayCount.yearFraction(rolledSettlement, paymentDate);

            remainingPeriods.add(new ScheduledPeriod(
                    periodIndex++,
                    unadjStart,
                    unadjEnd,
                    paymentDate,
                    accrualFraction,
                    timeToPayment,
                    couponAmount,
                    principalAmount,
                    totalCashFlow
            ));
        }

        if (remainingPeriods.isEmpty()) {
            throw new IllegalArgumentException(
                    "No future payment dates remain after applying rolling rule " + request.rollingRule());
        }

        return new BondSchedule(
                rolledSettlement,
                previousUnadjCouponDate,
                settlesOnCouponDate,
                remainingPeriods
        );
    }
}