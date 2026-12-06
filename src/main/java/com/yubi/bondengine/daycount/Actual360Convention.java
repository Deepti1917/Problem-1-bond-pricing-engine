package com.yubi.bondengine.daycount;

import com.yubi.bondengine.math.PrecisionContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class Actual360Convention implements DayCountConvention {

    private static final BigDecimal BASIS = BigDecimal.valueOf(360);

    @Override
    public BigDecimal yearFraction(LocalDate startDate, LocalDate endDate) {
        DayCountConvention.validateOrder(startDate, endDate);
        long days = ChronoUnit.DAYS.between(startDate, endDate);
        return BigDecimal.valueOf(days).divide(BASIS, PrecisionContext.MC);
    }
}