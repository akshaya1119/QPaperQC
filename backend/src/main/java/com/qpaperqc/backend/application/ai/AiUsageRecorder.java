package com.qpaperqc.backend.application.ai;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.AiUsageLog;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.AiUsageLogRepository;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Records each AI call's usage — the token counts the AI service returns with every answer, which
 * are what it bills on — and its cost at the model's list price, in US dollars. Never fails the
 * AI call: a recording problem is only logged.
 */
@Service
public class AiUsageRecorder {

    private static final Logger log = LoggerFactory.getLogger(AiUsageRecorder.class);

    /** List price in US dollars per million tokens: input, input served from the AI service's cache, output (thinking included). */
    public record Price(double input, double cachedInput, double output) {
    }

    /** Standard paid tier, checked 2026-11-03. A model not listed is recorded with a cost of 0. */
    static final Map<String, Price> PRICES = Map.of(
            "gemini-2.5-flash", new Price(0.30, 0.03, 2.50));

    private final AiUsageLogRepository repository;

    public AiUsageRecorder(AiUsageLogRepository repository) {
        this.repository = repository;
    }

    /**
     * @param model         the model asked (the response's own model name is used when it gives one)
     * @param purpose       what the call was for ("Digital Typing", an error rule's name…)
     * @param response      the AI service's response (its {@code usageMetadata} and {@code modelVersion})
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String model, String purpose, JsonNode response) {
        try {
            if (TenantContext.get() == null || response == null) {
                log.warn("AI usage not recorded (no tenant or response) for '{}'", purpose);
                return;
            }
            JsonNode usage = response.path("usageMetadata");
            if (usage.isMissingNode()) {
                return;
            }
            String version = response.path("modelVersion").asString("");
            String modelName = version.isBlank() ? model : version;
            AiUsageLog row = new AiUsageLog();
            row.setUsedAt(OffsetDateTime.now());
            row.setModel(fit(modelName, 80));
            row.setPurpose(fit(purpose == null || purpose.isBlank() ? "Other" : purpose, 150));
            row.setTransactionId(fit(MDC.get(AiUsageContext.MDC_TRANSACTION), 64));
            row.setPromptTokens(usage.path("promptTokenCount").asInt(0));
            row.setCachedTokens(usage.path("cachedContentTokenCount").asInt(0));
            row.setOutputTokens(usage.path("candidatesTokenCount").asInt(0));
            row.setThinkingTokens(usage.path("thoughtsTokenCount").asInt(0));
            row.setTotalTokens(usage.path("totalTokenCount").asInt(0));
            row.setCostUsd(cost(modelName, row.getPromptTokens(), row.getCachedTokens(),
                    row.getOutputTokens(), row.getThinkingTokens()));
            repository.save(row);
        } catch (RuntimeException e) {
            log.warn("AI usage could not be recorded for '{}': {}", purpose, e.getMessage());
        }
    }

    /** Cached tokens are part of the prompt count but billed at the cache price; thinking is billed as output. */
    static BigDecimal cost(String model, int prompt, int cached, int output, int thinking) {
        Price price = priceFor(model);
        if (price == null) {
            return BigDecimal.ZERO;
        }
        double usd = (Math.max(0, prompt - cached) * price.input() + cached * price.cachedInput()
                + (output + thinking) * price.output()) / 1_000_000d;
        return BigDecimal.valueOf(usd).setScale(8, RoundingMode.HALF_UP);
    }

    /** The listed price for a model, matching versioned names ("gemini-2.5-flash-001") to their family. */
    public static Price priceFor(String model) {
        if (model == null) {
            return null;
        }
        Price exact = PRICES.get(model);
        if (exact != null) {
            return exact;
        }
        return PRICES.entrySet().stream()
                .filter(e -> model.startsWith(e.getKey() + "-") && !model.startsWith(e.getKey() + "-lite"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private static String fit(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
