package com.yubi.bondengine.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

public record PricingResult(
        String bondId,
        BigDecimal dirtyPrice,
        BigDecimal cleanPrice,
        BigDecimal accruedInterest,
        BigDecimal modifiedDuration,
        BigDecimal convexity,
        BigDecimal yieldElasticity,
        List<CashFlowPeriod> schedule
) {
    public PricingResult {
        Objects.requireNonNull(bondId, "bondId must not be null");
        Objects.requireNonNull(dirtyPrice, "dirtyPrice must not be null");
        Objects.requireNonNull(cleanPrice, "cleanPrice must not be null");
        Objects.requireNonNull(accruedInterest, "accruedInterest must not be null");
        Objects.requireNonNull(modifiedDuration, "modifiedDuration must not be null");
        Objects.requireNonNull(convexity, "convexity must not be null");
        Objects.requireNonNull(yieldElasticity, "yieldElasticity must not be null");
        Objects.requireNonNull(schedule, "schedule must not be null");
        schedule = List.copyOf(schedule);
    }
}