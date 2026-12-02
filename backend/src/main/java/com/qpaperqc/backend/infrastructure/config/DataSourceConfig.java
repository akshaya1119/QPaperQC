package com.qpaperqc.backend.infrastructure.config;

import com.qpaperqc.backend.infrastructure.tenant.TenantDataSourceRegistry;
import com.qpaperqc.backend.infrastructure.tenant.TenantRoutingDataSource;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.Map;

@Configuration
public class DataSourceConfig {

    public static final String CONTROL_DATA_SOURCE = "controlDataSource";

    @Bean
    @Primary
    public DataSource routingDataSource(TenantDataSourceRegistry registry) {
        TenantRoutingDataSource routingDataSource = new TenantRoutingDataSource(registry);
        // Required by AbstractRoutingDataSource.afterPropertiesSet(), but unused —
        // determineTargetDataSource() is overridden to resolve tenants dynamically via the registry.
        routingDataSource.setTargetDataSources(Map.of());
        routingDataSource.afterPropertiesSet();
        return routingDataSource;
    }

    @Bean(CONTROL_DATA_SOURCE)
    public DataSource controlDataSource(ControlDataSourceProperties controlProperties) {
        return buildDataSource(controlProperties.jdbcUrl(), controlProperties.username(), controlProperties.password());
    }

    private DataSource buildDataSource(String jdbcUrl, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        // Unset, Hikari defaults minimumIdle to maximumPoolSize (10) and never trims idle
        // connections — every JVM instance (each local dev restart, plus production) would hold
        // 10 idle connections open forever against a shared Postgres with only 100 slots total.
        // This app's traffic is a handful of admin users, not a pool worth defaulting that high.
        config.setMaximumPoolSize(5);
        config.setMinimumIdle(1);
        config.setIdleTimeout(60_000);
        return new HikariDataSource(config);
    }
}
