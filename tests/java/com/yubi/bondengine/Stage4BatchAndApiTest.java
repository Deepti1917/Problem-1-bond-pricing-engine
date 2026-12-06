package com.yubi.bondengine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.api.BatchPricingRequest;
import com.yubi.bondengine.api.BondInputDto;
import com.yubi.bondengine.service.BatchPricingResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Stage4BatchAndApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void batchEndpoint_1000ValidPlus2Invalid_returns200PreservesOrderAndIsDeterministic() throws Exception {
        List<BondInputDto> items = new ArrayList<>(1002);

        // Invalid item #1 at index 0: bad frequency (3)
        items.add(new BondInputDto(
                "INVALID-FREQ", new BigDecimal("100"), new BigDecimal("0.05"), 3, new BigDecimal("0.05"),
                LocalDate.of(2026, 6, 15), LocalDate.of(2031, 6, 15),
                "THIRTY_360", "UNADJUSTED", "US"
        ));

        // 500 valid items (indices 1..500)
        for (int i = 1; i <= 500; i++) {
            items.add(validDto("BOND-" + i, i));
        }

        // Invalid item #2 at index 501: maturity <= settlement
        items.add(new BondInputDto(
                "INVALID-MATURITY", new BigDecimal("100"), new BigDecimal("0.05"), 2, new BigDecimal("0.05"),
                LocalDate.of(2026, 6, 15), LocalDate.of(2026, 6, 15),
                "THIRTY_360", "UNADJUSTED", "US"
        ));

        // 500 valid items (indices 502..1001)
        for (int i = 501; i <= 1000; i++) {
            items.add(validDto("BOND-" + i, i));
        }

        String payload = objectMapper.writeValueAsString(new BatchPricingRequest(items));

        BatchPricingResponse run1 = callBatch(payload);
        BatchPricingResponse run2 = callBatch(payload);

        assertEquals(1002, run1.totalCount());
        assertEquals(1000, run1.successCount());
        assertEquals(2, run1.failureCount());

        assertFalse(run1.results().get(0).success());
        assertEquals("VALIDATION_ERROR", run1.results().get(0).errorCode());
        assertFalse(run1.results().get(501).success());
        assertEquals("VALIDATION_ERROR", run1.results().get(501).errorCode());

        for (int i = 0; i < 1002; i++) {
            assertEquals(i, run1.results().get(i).index());
            assertEquals(run1.results().get(i), run2.results().get(i),
                    "Deterministic mismatch at index " + i);
        }

        assertNotNull(run1.p50LatencyMs());
        assertNotNull(run1.p95LatencyMs());
        assertNotNull(run1.p99LatencyMs());
    }

    @Test
    void batchEndpoint_exceeding10000Items_returns413() throws Exception {
        List<BondInputDto> oversized = new ArrayList<>(10_001);
        BondInputDto template = validDto("OVERSIZED", 1);
        for (int i = 0; i < 10_001; i++) {
            oversized.add(template);
        }

        mockMvc.perform(post("/api/v1/bonds/batch-price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchPricingRequest(oversized))))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.errorCode").value("BATCH_LIMIT_EXCEEDED"));
    }

    @Test
    void singleEndpoints_priceAndSchedule_workAndValidate() throws Exception {
        BondInputDto parBond = new BondInputDto(
                "API-PAR", new BigDecimal("100"), new BigDecimal("0.06"), 2, new BigDecimal("0.06"),
                LocalDate.of(2026, 6, 15), LocalDate.of(2031, 6, 15),
                "THIRTY_360", "UNADJUSTED", "US"
        );

        mockMvc.perform(post("/api/v1/bonds/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(parBond)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bondId").value("API-PAR"))
                .andExpect(jsonPath("$.cleanPrice").value(100.0));

        mockMvc.perform(post("/api/v1/bonds/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(parBond)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10));

        BondInputDto invalid = new BondInputDto(
                "API-BAD", new BigDecimal("-50"), new BigDecimal("0.06"), 2, new BigDecimal("0.06"),
                LocalDate.of(2026, 6, 15), LocalDate.of(2031, 6, 15),
                "THIRTY_360", "UNADJUSTED", "US"
        );

        mockMvc.perform(post("/api/v1/bonds/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    private BatchPricingResponse callBatch(String jsonPayload) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/bonds/batch-price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonPayload))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), BatchPricingResponse.class);
    }

    private BondInputDto validDto(String id, int seed) {
        return new BondInputDto(
                id,
                new BigDecimal("100"),
                new BigDecimal("0.05"),
                2,
                BigDecimal.valueOf(400 + (seed % 200)).divide(BigDecimal.valueOf(10_000)),
                LocalDate.of(2026, 6, 15),
                LocalDate.of(2031, 6, 15),
                "THIRTY_360",
                "MODIFIED_FOLLOWING",
                "US"
        );
    }
}