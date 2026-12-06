package com.yubi.bondengine.service;

import com.yubi.bondengine.api.BondInputDto;
import com.yubi.bondengine.domain.BatchItemResult;
import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.PricingResult;
import com.yubi.bondengine.engine.BondPricingEngine;
import org.HdrHistogram.Histogram;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

@Service
public class BatchPricingService {

    public static final int MAX_BATCH_SIZE = 10_000;
    private static final int MAX_CONCURRENCY = 256;
    private static final BigDecimal MICROS_PER_MS = BigDecimal.valueOf(1_000);
    private static final BigDecimal NANOS_PER_MS = BigDecimal.valueOf(1_000_000);

    private final BondPricingEngine pricingEngine;

    public BatchPricingService(BondPricingEngine pricingEngine) {
        this.pricingEngine = Objects.requireNonNull(pricingEngine, "pricingEngine must not be null");
    }

    public BatchPricingResponse priceBatch(List<BondInputDto> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            throw new IllegalArgumentException("Batch must contain at least 1 bond");
        }
        if (inputs.size() > MAX_BATCH_SIZE) {
            throw new BatchSizeLimitExceededException(
                    "Batch size " + inputs.size() + " exceeds maximum allowed limit of " + MAX_BATCH_SIZE);
        }

        int n = inputs.size();
        BatchItemResult[] orderedResults = new BatchItemResult[n];
        long[] itemLatenciesMicros = new long[n];
        Semaphore concurrencyGuard = new Semaphore(MAX_CONCURRENCY);

        long batchStartNanos = System.nanoTime();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                final int index = i;
                final BondInputDto dto = inputs.get(i);
                futures.add(executor.submit(() -> {
                    boolean acquired = false;
                    try {
                        concurrencyGuard.acquire();
                        acquired = true;
                        long itemStart = System.nanoTime();
                        orderedResults[index] = evaluateSingleItem(index, dto);
                        long elapsedMicros = Math.max(0L, (System.nanoTime() - itemStart) / 1_000L);
                        itemLatenciesMicros[index] = elapsedMicros;
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        String id = (dto == null) ? "UNSPECIFIED" : dto.safeBondId();
                        orderedResults[index] = BatchItemResult.failure(
                                index, id, "EXECUTION_INTERRUPTED", "Batch item execution was interrupted");
                    } finally {
                        if (acquired) {
                            concurrencyGuard.release();
                        }
                    }
                }));
            }

            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Batch execution interrupted", ex);
                } catch (ExecutionException ex) {
                    throw new IllegalStateException("Unexpected batch worker failure", ex.getCause());
                }
            }
        }

        long batchElapsedNanos = Math.max(0L, System.nanoTime() - batchStartNanos);

        Histogram histogram = new Histogram(3);
        int successCount = 0;
        int failureCount = 0;
        for (int i = 0; i < n; i++) {
            histogram.recordValue(itemLatenciesMicros[i]);
            if (orderedResults[i].success()) {
                successCount++;
            } else {
                failureCount++;
            }
        }

        return new BatchPricingResponse(
                n,
                successCount,
                failureCount,
                nanosToMs(batchElapsedNanos),
                microsToMs(histogram.getValueAtPercentile(50.0)),
                microsToMs(histogram.getValueAtPercentile(95.0)),
                microsToMs(histogram.getValueAtPercentile(99.0)),
                Arrays.asList(orderedResults)
        );
    }

    private BatchItemResult evaluateSingleItem(int index, BondInputDto dto) {
        if (dto == null) {
            return BatchItemResult.failure(index, "UNSPECIFIED", "VALIDATION_ERROR", "Bond item must not be null");
        }
        String bondId = dto.safeBondId();
        try {
            BondRequest request = dto.toBondRequest();
            PricingResult pricingResult = pricingEngine.price(request);
            return BatchItemResult.success(index, request.bondId(), pricingResult);
        } catch (IllegalArgumentException ex) {
            return BatchItemResult.failure(index, bondId, "VALIDATION_ERROR", ex.getMessage());
        } catch (Exception ex) {
            return BatchItemResult.failure(index, bondId, "PRICING_ERROR",
                    ex.getMessage() != null ? ex.getMessage() : "Unexpected pricing failure");
        }
    }

    private static BigDecimal microsToMs(long micros) {
        return BigDecimal.valueOf(micros).divide(MICROS_PER_MS, 3, RoundingMode.HALF_EVEN);
    }

    private static BigDecimal nanosToMs(long nanos) {
        return BigDecimal.valueOf(nanos).divide(NANOS_PER_MS, 3, RoundingMode.HALF_EVEN);
    }

    public static final class BatchSizeLimitExceededException extends RuntimeException {
        public BatchSizeLimitExceededException(String message) {
            super(message);
        }
    }
}