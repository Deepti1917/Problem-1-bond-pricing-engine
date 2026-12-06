package com.yubi.bondengine.daycount;

import com.yubi.bondengine.math.PrecisionContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;

public final class ActualActualIsdaConvention implements DayCountConvention {

    private static final BigDecimal NON_LEAP_BASIS = BigDecimal.valueOf(365);
    private static final BigDecimal LEAP_BASIS = BigDecimal.valueOf(366);

    @Override
    public BigDecimal yearFraction(LocalDate startDate, LocalDate endDate) {
        DayCountConvention.validateOrder(startDate, endDate);
        if (startDate.equals(endDate)) {
            return BigDecimal.ZERO;
        }

        BigDecimal totalFraction = BigDecimal.ZERO;
        for (int year = startDate.getYear(); year <= endDate.getYear(); year++) {
            LocalDate segmentStart = (year == startDate.getYear())
                    ? startDate
                    : LocalDate.of(year, 1, 1);
            LocalDate segmentEnd = (year == endDate.getYear())
                    ? endDate
                    : LocalDate.of(year + 1, 1, 1);

            long daysInSegment = ChronoUnit.DAYS.between(segmentStart, segmentEnd);
            if (daysInSegment > 0) {
                BigDecimal basis = Year.isLeap(year) ? LEAP_BASIS : NON_LEAP_BASIS;
                BigDecimal segmentFraction = BigDecimal.valueOf(daysInSegment)
                        .divide(basis, PrecisionContext.MC);
                totalFraction = totalFraction.add(segmentFraction, PrecisionContext.MC);
            }
        }
        return totalFraction;
    }
}