package com.yubi.bondengine.rolling;

import de.focus_shift.jollyday.core.HolidayManager;

import java.time.LocalDate;
import java.util.Objects;

public final class FollowingRule implements DateRollingRule {

    @Override
    public LocalDate roll(LocalDate date, String calendarCode) {
        Objects.requireNonNull(date, "date must not be null");
        HolidayManager manager = DateRollingRule.resolveHolidayManager(calendarCode);
        LocalDate current = date;
        while (!DateRollingRule.isBusinessDay(current, manager)) {
            current = current.plusDays(1);
        }
        return current;
    }
}