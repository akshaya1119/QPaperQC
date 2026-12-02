package com.qpaperqc.backend.application.ai;

import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AiUsageRecorderTest {

    @Test
    void costsAtListPriceWithCacheAndThinking() {
        // 1M prompt tokens of which 200k cached, 100k output + 50k thinking on gemini-2.5-flash:
        // 800k × $0.30 + 200k × $0.03 + 150k × $2.50 = 0.24 + 0.006 + 0.375 = $0.621
        assertEquals(new BigDecimal("0.62100000"), AiUsageRecorder.cost("gemini-2.5-flash", 1_000_000, 200_000, 100_000, 50_000));
        assertEquals(new BigDecimal("0.62100000"), AiUsageRecorder.cost("gemini-2.5-flash-001", 1_000_000, 200_000, 100_000, 50_000));
        assertEquals(BigDecimal.ZERO, AiUsageRecorder.cost("some-other-model", 1_000, 0, 1_000, 0));
        assertNull(AiUsageRecorder.priceFor("gemini-2.5-flash-lite"));
    }

    @Test
    void workerThreadsCarryTenantAndManuscript() throws Exception {
        UUID tenant = UUID.randomUUID();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            TenantContext.set(tenant);
            MDC.put(AiUsageContext.MDC_TRANSACTION, "PM-1");
            String seen = CompletableFuture.supplyAsync(() -> TenantContext.get() + "/" + MDC.get(AiUsageContext.MDC_TRANSACTION),
                    AiUsageContext.propagating(pool)).get();
            assertEquals(tenant + "/PM-1", seen);
            // Nothing is left behind on the pool thread afterwards.
            assertEquals("null/null", CompletableFuture.supplyAsync(
                    () -> TenantContext.get() + "/" + MDC.get(AiUsageContext.MDC_TRANSACTION), pool).get());
        } finally {
            TenantContext.clear();
            MDC.clear();
            pool.shutdown();
        }
    }
}
