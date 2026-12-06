package com.yubi.bondengine.daycount;

import com.yubi.bondengine.math.PrecisionContext;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class Thirty360Convention implements DayCountConvention {

    private static final BigDecimal BASIS = BigDecimal.valueOf(360);

    @Override
    public BigDecimal yearFraction(LocalDate startDate, LocalDate endDate) {
        DayCountConvention.validateOrder(startDate, endDate);
        if (startDate.equals(endDate)) {
            return BigDecimal.ZERO;
        }

        int d1Prime = Math.min(startDate.getDayOfMonth(), 30);
        int d2Raw = endDate.getDayOfMonth();
        int d2Prime = (d2Raw == 31 && d1Prime == 30) ? 30 : d2Raw;

        long days = 360L * (endDate.getYear() - startDate.getYear())
                + 30L * (endDate.getMonthValue() - startDate.getMonthValue())
                + (d2Prime - d1Prime);

        return BigDecimal.valueOf(days).divide(BASIS, PrecisionContext.MC);
    }
}