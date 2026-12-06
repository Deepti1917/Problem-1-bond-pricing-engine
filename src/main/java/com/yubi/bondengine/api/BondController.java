package com.yubi.bondengine.api;

import com.yubi.bondengine.domain.BondRequest;
import com.yubi.bondengine.domain.CashFlowPeriod;
import com.yubi.bondengine.domain.PricingResult;
import com.yubi.bondengine.engine.BondPricingEngine;
import com.yubi.bondengine.service.BatchPricingResponse;
import com.yubi.bondengine.service.BatchPricingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/bonds")
public class BondController {

    private static final Logger log = LoggerFactory.getLogger(BondController.class);

    private final BondPricingEngine pricingEngine;
    private final BatchPricingService batchPricingService;

    public BondController(BondPricingEngine pricingEngine, BatchPricingService batchPricingService) {
        this.pricingEngine = pricingEngine;
        this.batchPricingService = batchPricingService;
    }

    @PostMapping("/price")
    public ResponseEntity<PricingResult> priceBond(@RequestBody BondInputDto input) {
        long startNanos = System.nanoTime();
        if (input == null) {
            throw new IllegalArgumentException("Request body must not be null");
        }
        BondRequest request = input.toBondRequest();
        PricingResult result = pricingEngine.price(request);
        logRequest("/api/v1/bonds/price", HttpStatus.OK.value(), 1, "NONE", startNanos);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/schedule")
    public ResponseEntity<List<CashFlowPeriod>> generateSchedule(@RequestBody BondInputDto input) {
        long startNanos = System.nanoTime();
        if (input == null) {
            throw new IllegalArgumentException("Request body must not be null");
        }
        BondRequest request = input.toBondRequest();
        List<CashFlowPeriod> schedule = pricingEngine.generateSchedule(request);
        logRequest("/api/v1/bonds/schedule", HttpStatus.OK.value(), 1, "NONE", startNanos);
        return ResponseEntity.ok(schedule);
    }

    @PostMapping("/batch-price")
    public ResponseEntity<BatchPricingResponse> priceBatch(@RequestBody BatchPricingRequest request) {
        long startNanos = System.nanoTime();
        if (request == null || request.bonds() == null) {
            throw new IllegalArgumentException("bonds list must not be null");
        }
        int batchSize = request.bonds().size();
        BatchPricingResponse response = batchPricingService.priceBatch(request.bonds());
        logRequest("/api/v1/bonds/batch-price", HttpStatus.OK.value(), batchSize, "NONE", startNanos);
        return ResponseEntity.ok(response);
    }

    @ExceptionHandler(BatchPricingService.BatchSizeLimitExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleBatchLimitExceeded(
            BatchPricingService.BatchSizeLimitExceededException ex) {
        log.warn("ts={} endpoint=/api/v1/bonds/batch-price status=413 errorCode=BATCH_LIMIT_EXCEEDED", Instant.now());
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ApiErrorResponse(Instant.now(), 413, "BATCH_LIMIT_EXCEEDED", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleValidationError(IllegalArgumentException ex) {
        log.warn("ts={} status=400 errorCode=VALIDATION_ERROR", Instant.now());
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse(Instant.now(), 400, "VALIDATION_ERROR", ex.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleMalformedJson(HttpMessageNotReadableException ex) {
        log.warn("ts={} status=400 errorCode=MALFORMED_REQUEST", Instant.now());
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse(Instant.now(), 400, "MALFORMED_REQUEST", "Malformed JSON request payload"));
    }

    private void logRequest(String endpoint, int status, int batchSize, String errorCode, long startNanos) {
        long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
        log.info("ts={} endpoint={} status={} batchSize={} errorCode={} latencyMs={}",
                Instant.now(), endpoint, status, batchSize, errorCode, latencyMs);
    }
}