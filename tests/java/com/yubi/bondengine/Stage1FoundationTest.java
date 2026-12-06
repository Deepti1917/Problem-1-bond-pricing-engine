package com.yubi.bondengine;

import com.yubi.bondengine.daycount.DayCountConvention;
import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.DayCountConventionType;
import com.yubi.bondengine.domain.RollingRuleType;
import com.yubi.bondengine.math.PrecisionContext;
import com.yubi.bondengine.rolling.DateRollingRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Stage1FoundationTest {

    static Stream<Arguments> dayCountCases() {
        return Stream.of(
                // 1. 30/360 US: D1=31 -> D1'=30, D2=31 & D1'=30 -> D2'=30 => 30/360
                Arguments.of(DayCountConventionType.THIRTY_360,
                        LocalDate.of(2025, 1, 31), LocalDate.of(2025, 3, 1),
                        BigDecimal.valueOf(31).divide(BigDecimal.valueOf(360), PrecisionContext.MC)),

                // 2. 30/360 US: D1=30 -> D1'=30, D2=31 -> D2'=30 => 30/360
                Arguments.of(DayCountConventionType.THIRTY_360,
                        LocalDate.of(2025, 3, 30), LocalDate.of(2025, 4, 30),
                        BigDecimal.valueOf(30).divide(BigDecimal.valueOf(360), PrecisionContext.MC)),

                // 3. 30/360 US Non-EOM: Feb 28 to Mar 31 -> D1'=28, D2'=31 (since D1' != 30) => 33/360
                Arguments.of(DayCountConventionType.THIRTY_360,
                        LocalDate.of(2025, 2, 28), LocalDate.of(2025, 3, 31),
                        BigDecimal.valueOf(33).divide(BigDecimal.valueOf(360), PrecisionContext.MC)),

                // 4. 30/360 US Leap Feb 29: Feb 29, 2024 to Aug 31, 2024 -> D1'=29, D2'=31 => 182/360
                Arguments.of(DayCountConventionType.THIRTY_360,
                        LocalDate.of(2024, 2, 29), LocalDate.of(2024, 8, 31),
                        BigDecimal.valueOf(182).divide(BigDecimal.valueOf(360), PrecisionContext.MC)),

                // 5. ACT/360 across Feb 29 leap year: 2024-01-15 to 2024-07-15 = 182 days => 182/360
                Arguments.of(DayCountConventionType.ACTUAL_360,
                        LocalDate.of(2024, 1, 15), LocalDate.of(2024, 7, 15),
                        BigDecimal.valueOf(182).divide(BigDecimal.valueOf(360), PrecisionContext.MC)),

                // 6. ACT/365 across Feb 29 leap year: 2024-01-15 to 2024-07-15 = 182 days => 182/365
                Arguments.of(DayCountConventionType.ACTUAL_365,
                        LocalDate.of(2024, 1, 15), LocalDate.of(2024, 7, 15),
                        BigDecimal.valueOf(182).divide(BigDecimal.valueOf(365), PrecisionContext.MC)),

                // 7. ACT/ACT ISDA full leap year: 2024-01-01 to 2025-01-01 = 366/366 = 1
                Arguments.of(DayCountConventionType.ACTUAL_ACTUAL_ISDA,
                        LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1),
                        BigDecimal.ONE),

                // 8. ACT/ACT ISDA split non-leap (2023) & leap (2024): 184/365 + 182/366
                Arguments.of(DayCountConventionType.ACTUAL_ACTUAL_ISDA,
                        LocalDate.of(2023, 7, 1), LocalDate.of(2024, 7, 1),
                        BigDecimal.valueOf(184).divide(BigDecimal.valueOf(365), PrecisionContext.MC)
                                .add(BigDecimal.valueOf(182).divide(BigDecimal.valueOf(366), PrecisionContext.MC), PrecisionContext.MC))
        );
    }

    @ParameterizedTest
    @MethodSource("dayCountCases")
    void testDayCountConventions(
            DayCountConventionType type,
            LocalDate start,
            LocalDate end,
            BigDecimal expected
    ) {
        DayCountConvention convention = DayCountConvention.of(type);
        BigDecimal actual = convention.yearFraction(start, end);
        assertEquals(0, expected.compareTo(actual),
                () -> "Expected " + expected + " but got " + actual);
    }

    @Test
    void testDateRollingRulesIncludingSaturdayMonthEnd() {
        // 2026-01-31 is a Saturday at month-end
        LocalDate saturdayMonthEnd = LocalDate.of(2026, 1, 31);

        assertEquals(LocalDate.of(2026, 1, 31),
                DateRollingRule.of(RollingRuleType.UNADJUSTED).roll(saturdayMonthEnd, "US"));

        assertEquals(LocalDate.of(2026, 2, 2),
                DateRollingRule.of(RollingRuleType.FOLLOWING).roll(saturdayMonthEnd, "US"));

        // Modified Following rolls back to Friday 2026-01-30 rather than crossing into February
        assertEquals(LocalDate.of(2026, 1, 30),
                DateRollingRule.of(RollingRuleType.MODIFIED_FOLLOWING).roll(saturdayMonthEnd, "US"));

        // US New Year's Day (Thursday 2026-01-01) rolls forward to Friday 2026-01-02
        LocalDate usNewYear = LocalDate.of(2026, 1, 1);
        assertEquals(LocalDate.of(2026, 1, 2),
                DateRollingRule.of(RollingRuleType.FOLLOWING).roll(usNewYear, "US"));
    }

    @Test
    void testBondRequestValidation() {
        BondRequest valid = new BondRequest(
                "UST-5Y",
                new BigDecimal("100"),
                new BigDecimal("0.05"),
                2,
                new BigDecimal("0.045"),
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2031, 1, 15),
                DayCountConventionType.THIRTY_360,
                RollingRuleType.MODIFIED_FOLLOWING,
                "US"
        );
        assertEquals("UST-5Y", valid.bondId());
        assertTrue(valid.faceValue().compareTo(BigDecimal.ZERO) > 0);

        // Reject invalid frequency (3)
        assertThrows(IllegalArgumentException.class, () -> new BondRequest(
                "BAD-FREQ", BigDecimal.valueOf(100), BigDecimal.valueOf(0.05), 3,
                BigDecimal.valueOf(0.05), LocalDate.of(2026, 1, 15), LocalDate.of(2028, 1, 15),
                DayCountConventionType.THIRTY_360, RollingRuleType.UNADJUSTED, "US"
        ));

        // Reject maturity <= settlement
        assertThrows(IllegalArgumentException.class, () -> new BondRequest(
                "BAD-MAT", BigDecimal.valueOf(100), BigDecimal.valueOf(0.05), 2,
                BigDecimal.valueOf(0.05), LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 15),
                DayCountConventionType.THIRTY_360, RollingRuleType.UNADJUSTED, "US"
        ));
    }
}