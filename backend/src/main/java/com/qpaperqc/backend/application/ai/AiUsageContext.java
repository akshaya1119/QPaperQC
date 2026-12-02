package com.qpaperqc.backend.application.ai;

import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import org.slf4j.MDC;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Which manuscript an AI call is for, so its usage is recorded against it — kept in the logging
 * context (MDC) of the thread doing the work. Worker pools that make AI calls are wrapped with
 * {@link #propagating}, so their threads carry the tenant and this context too.
 */
public final class AiUsageContext {

    /** MDC key: the manuscript (transaction id) the AI calls on this thread are for. */
    public static final String MDC_TRANSACTION = "aiTransaction";

    private AiUsageContext() {
    }

    /** Runs each task with the submitting thread's tenant and logging context. */
    public static Executor propagating(Executor delegate) {
        return task -> {
            UUID tenantId = TenantContext.get();
            Map<String, String> mdc = MDC.getCopyOfContextMap();
            delegate.execute(() -> {
                UUID previousTenant = TenantContext.get();
                Map<String, String> previousMdc = MDC.getCopyOfContextMap();
                if (tenantId != null) {
                    TenantContext.set(tenantId);
                }
                if (mdc != null) {
                    MDC.setContextMap(mdc);
                }
                try {
                    task.run();
                } finally {
                    if (previousTenant == null) {
                        TenantContext.clear();
                    } else {
                        TenantContext.set(previousTenant);
                    }
                    if (previousMdc == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previousMdc);
                    }
                }
            });
        };
    }
}
