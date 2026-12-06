package com.yubi.bondengine.domain;

import java.util.Objects;

public record BatchItemResult(
        int index,
        String bondId,
        boolean success,
        PricingResult result,
        String errorCode,
        String errorMessage
) {
    public BatchItemResult {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        Objects.requireNonNull(bondId, "bondId must not be null");
        if (success) {
            Objects.requireNonNull(result, "result must not be null when success is true");
            if (errorCode != null || errorMessage != null) {
                throw new IllegalArgumentException("error fields must be null when success is true");
            }
        } else {
            if (result != null) {
                throw new IllegalArgumentException("result must be null when success is false");
            }
            if (errorCode == null || errorCode.isBlank() || errorMessage == null || errorMessage.isBlank()) {
                throw new IllegalArgumentException("errorCode and errorMessage must be present when success is false");
            }
        }
    }

    public static BatchItemResult success(int index, String bondId, PricingResult result) {
        return new BatchItemResult(index, bondId, true, result, null, null);
    }

    public static BatchItemResult failure(int index, String bondId, String errorCode, String errorMessage) {
        return new BatchItemResult(index, bondId, false, null, errorCode, errorMessage);
    }
}