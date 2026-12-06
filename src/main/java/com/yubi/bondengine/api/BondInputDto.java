package com.yubi.bondengine.api;

import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.DayCountConventionType;
import com.yubi.bondengine.domain.RollingRuleType;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BondInputDto(
        String bondId,
        BigDecimal faceValue,
        BigDecimal couponRate,
        Integer frequency,
        BigDecimal yieldToMaturity,
        LocalDate settlementDate,
        LocalDate maturityDate,
        String dayCountConvention,
        String rollingRule,
        String holidayCalendar
) {
    public String safeBondId() {
        return (bondId == null || bondId.isBlank()) ? "UNSPECIFIED" : bondId.trim();
    }

    public BondRequest toBondRequest() {
        if (frequency == null) {
            throw new IllegalArgumentException("frequency must not be null");
        }
        if (dayCountConvention == null || dayCountConvention.isBlank()) {
            throw new IllegalArgumentException("dayCountConvention must not be blank");
        }
        if (rollingRule == null || rollingRule.isBlank()) {
            throw new IllegalArgumentException("rollingRule must not be blank");
        }

        DayCountConventionType dcType;
        try {
            dcType = DayCountConventionType.valueOf(dayCountConvention.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported dayCountConvention: " + dayCountConvention);
        }

        RollingRuleType rrType;
        try {
            rrType = RollingRuleType.valueOf(rollingRule.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported rollingRule: " + rollingRule);
        }

        return new BondRequest(
                bondId,
                faceValue,
                couponRate,
                frequency,
                yieldToMaturity,
                settlementDate,
                maturityDate,
                dcType,
                rrType,
                holidayCalendar
        );
    }
}