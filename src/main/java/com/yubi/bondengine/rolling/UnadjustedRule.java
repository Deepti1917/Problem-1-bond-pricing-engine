package com.yubi.bondengine.rolling;

import java.time.LocalDate;
import java.util.Objects;

public final class UnadjustedRule implements DateRollingRule {

    @Override
    public LocalDate roll(LocalDate date, String calendarCode) {
        Objects.requireNonNull(date, "date must not be null");
        DateRollingRule.resolveHolidayManager(calendarCode);
        return date;
    }
}