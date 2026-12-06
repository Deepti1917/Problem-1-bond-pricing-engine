package com.yubi.bondengine.domain;

import com.yubi.bondengine.math.PrecisionContext;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BondRequest(
        String bondId,
        BigDecimal faceValue,
        BigDecimal couponRate,
        int frequency,
        BigDecimal yieldToMaturity,
        LocalDate settlementDate,
        LocalDate maturityDate,
        DayCountConventionType dayCountConvention,
        RollingRuleType rollingRule,
        String holidayCalendar
) {
    public BondRequest {
        if (faceValue == null || faceValue.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("faceValue must be strictly positive");
        }
        if (couponRate == null || couponRate.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("couponRate must be non-negative");
        }
        if (frequency != 1 && frequency != 2 && frequency != 4) {
            throw new IllegalArgumentException("frequency must be 1, 2, or 4");
        }
        if (yieldToMaturity == null) {
            throw new IllegalArgumentException("yieldToMaturity must not be null");
        }
        BigDecimal periodicGrowth = BigDecimal.ONE.add(
                yieldToMaturity.divide(BigDecimal.valueOf(frequency), PrecisionContext.MC),
                PrecisionContext.MC
        );
        if (periodicGrowth.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("1 + yieldToMaturity / frequency must be strictly positive");
        }
        if (settlementDate == null) {
            throw new IllegalArgumentException("settlementDate must not be null");
        }
        if (maturityDate == null || !maturityDate.isAfter(settlementDate)) {
            throw new IllegalArgumentException("maturityDate must be strictly after settlementDate");
        }
        if (dayCountConvention == null) {
            throw new IllegalArgumentException("dayCountConvention must not be null");
        }
        if (rollingRule == null) {
            throw new IllegalArgumentException("rollingRule must not be null");
        }
        if (holidayCalendar == null || holidayCalendar.isBlank()) {
            throw new IllegalArgumentException("holidayCalendar must be explicitly provided");
        }
        bondId = (bondId == null || bondId.isBlank()) ? "UNSPECIFIED" : bondId.trim();
        holidayCalendar = holidayCalendar.trim();
    }
}