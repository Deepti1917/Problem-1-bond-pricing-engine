package com.yubi.bondengine.math;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

public final class PrecisionContext {

    public static final MathContext MC = MathContext.DECIMAL128;
    public static final int OUTPUT_SCALE = 8;
    public static final RoundingMode OUTPUT_ROUNDING = RoundingMode.HALF_EVEN;

    private PrecisionContext() {
    }

    public static BigDecimal roundOutput(BigDecimal value) {
        return value.setScale(OUTPUT_SCALE, OUTPUT_ROUNDING);
    }
}