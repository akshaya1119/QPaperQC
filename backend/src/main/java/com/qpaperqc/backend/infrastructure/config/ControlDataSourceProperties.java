package com.qpaperqc.backend.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.datasource.control")
public record ControlDataSourceProperties(String jdbcUrl, String username, String password) {
}
