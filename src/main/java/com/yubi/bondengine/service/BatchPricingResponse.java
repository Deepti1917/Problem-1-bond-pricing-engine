package com.yubi.bondengine.service;

import com.yubi.bondengine.domain.BatchItemResult;

import java.math.BigDecimal;
import java.util.List;

public record BatchPricingResponse(
        int totalCount,
        int successCount,
        int failureCount,
        BigDecimal totalDurationMs,
        BigDecimal p50LatencyMs,
        BigDecimal p95LatencyMs,
        BigDecimal p99LatencyMs,
        List<BatchItemResult> results
) {
    public BatchPricingResponse {
        results = List.copyOf(results);
    }
}