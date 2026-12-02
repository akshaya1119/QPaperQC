package com.qpaperqc.backend.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gemini.api")
public record GeminiProperties(
        String key,
        String url,
        String model,
        int timeoutSeconds,
        int httpTimeoutSeconds,
        int maxRetries,
        int maxOutputTokens,
        int extractionPagesPerChunk,
        int extractionConcurrency
) {
}
