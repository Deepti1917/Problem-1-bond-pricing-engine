package com.yubi.bondengine.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

public record CashFlowPeriod(
        int periodIndex,
        LocalDate unadjustedStartDate,
        LocalDate unadjustedEndDate,
        LocalDate paymentDate,
        BigDecimal accrualFraction,
        BigDecimal timeToPayment,
        BigDecimal couponAmount,
        BigDecimal principalAmount,
        BigDecimal totalCashFlow,
        BigDecimal discountFactor,
        BigDecimal presentValue
) {
    public CashFlowPeriod {
        if (periodIndex <= 0) {
            throw new IllegalArgumentException("periodIndex must be >= 1");
        }
        Objects.requireNonNull(unadjustedStartDate, "unadjustedStartDate must not be null");
        Objects.requireNonNull(unadjustedEndDate, "unadjustedEndDate must not be null");
        Objects.requireNonNull(paymentDate, "paymentDate must not be null");
        Objects.requireNonNull(accrualFraction, "accrualFraction must not be null");
        Objects.requireNonNull(timeToPayment, "timeToPayment must not be null");
        Objects.requireNonNull(couponAmount, "couponAmount must not be null");
        Objects.requireNonNull(principalAmount, "principalAmount must not be null");
        Objects.requireNonNull(totalCashFlow, "totalCashFlow must not be null");
        Objects.requireNonNull(discountFactor, "discountFactor must not be null");
        Objects.requireNonNull(presentValue, "presentValue must not be null");
    }
}