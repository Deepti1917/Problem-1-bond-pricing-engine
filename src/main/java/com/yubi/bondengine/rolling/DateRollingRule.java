package com.yubi.bondengine.rolling;

import com.yubi.bondengine.domain.RollingRuleType;
import de.focus_shift.jollyday.core.HolidayManager;
import de.focus_shift.jollyday.core.ManagerParameters;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Objects;

public interface DateRollingRule {

    LocalDate roll(LocalDate date, String calendarCode);

    static boolean isBusinessDay(LocalDate date, HolidayManager holidayManager) {
        DayOfWeek day = date.getDayOfWeek();
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
            return false;
        }
        return !holidayManager.isHoliday(date);
    }

    static HolidayManager resolveHolidayManager(String calendarCode) {
        if (calendarCode == null || calendarCode.isBlank()) {
            throw new IllegalArgumentException("calendarCode must not be blank");
        }
        return HolidayManager.getInstance(ManagerParameters.create(calendarCode.trim()));
    }

    static DateRollingRule of(RollingRuleType type) {
        Objects.requireNonNull(type, "RollingRuleType must not be null");
        return switch (type) {
            case UNADJUSTED -> new UnadjustedRule();
            case FOLLOWING -> new FollowingRule();
            case MODIFIED_FOLLOWING -> new ModifiedFollowingRule();
        };
    }
}