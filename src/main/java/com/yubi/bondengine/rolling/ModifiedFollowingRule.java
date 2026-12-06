package com.yubi.bondengine.rolling;

import de.focus_shift.jollyday.core.HolidayManager;

import java.time.LocalDate;
import java.util.Objects;

public final class ModifiedFollowingRule implements DateRollingRule {

    @Override
    public LocalDate roll(LocalDate date, String calendarCode) {
        Objects.requireNonNull(date, "date must not be null");
        HolidayManager manager = DateRollingRule.resolveHolidayManager(calendarCode);
        LocalDate forward = date;
        while (!DateRollingRule.isBusinessDay(forward, manager)) {
            forward = forward.plusDays(1);
        }
        if (forward.getMonthValue() == date.getMonthValue()) {
            return forward;
        }
        LocalDate backward = date;
        while (!DateRollingRule.isBusinessDay(backward, manager)) {
            backward = backward.minusDays(1);
        }
        return backward;
    }
}