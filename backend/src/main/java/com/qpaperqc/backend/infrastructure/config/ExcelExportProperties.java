package com.qpaperqc.backend.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "excel")
public record ExcelExportProperties(
        boolean renderEquations,
        int equationMaxSurroundingChars
) {
}
