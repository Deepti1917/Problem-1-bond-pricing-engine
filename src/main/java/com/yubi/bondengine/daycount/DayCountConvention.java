package com.yubi.bondengine.daycount;

import com.yubi.bondengine.domain.DayCountConventionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

public interface DayCountConvention {

    BigDecimal yearFraction(LocalDate startDate, LocalDate endDate);

    static void validateOrder(LocalDate startDate, LocalDate endDate) {
        Objects.requireNonNull(startDate, "startDate must not be null");
        Objects.requireNonNull(endDate, "endDate must not be null");
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("endDate must not be before startDate");
        }
    }

    static DayCountConvention of(DayCountConventionType type) {
        Objects.requireNonNull(type, "DayCountConventionType must not be null");
        return switch (type) {
            case THIRTY_360 -> new Thirty360Convention();
            case ACTUAL_360 -> new Actual360Convention();
            case ACTUAL_365 -> new Actual365Convention();
            case ACTUAL_ACTUAL_ISDA -> new ActualActualIsdaConvention();
        };
    }
}