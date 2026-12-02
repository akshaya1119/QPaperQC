package com.qpaperqc.backend.infrastructure.tenant;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.Tenant;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.TenantStatus;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.TenantRepository;
import com.qpaperqc.backend.infrastructure.security.CryptoService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TenantDataSourceRegistry {

    private final TenantRepository tenantRepository;
    private final CryptoService cryptoService;
    private final ConcurrentHashMap<UUID, DataSource> cache = new ConcurrentHashMap<>();

    public TenantDataSourceRegistry(TenantRepository tenantRepository, CryptoService cryptoService) {
        this.tenantRepository = tenantRepository;
        this.cryptoService = cryptoService;
    }

    public DataSource dataSourceFor(UUID tenantId) {
        if (tenantId == null) {
            throw new IllegalStateException("No tenant context set for this request");
        }

        // Status is checked on every call, not just on cache miss — otherwise suspending a
        // tenant would have no effect on requests routed through an already-cached datasource.
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new IllegalStateException("Unknown tenant: " + tenantId));

        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new IllegalStateException("Tenant is not active: " + tenantId);
        }

        return cache.computeIfAbsent(tenantId, id -> buildDataSource(tenant));
    }

    private DataSource buildDataSource(Tenant tenant) {
        String password = cryptoService.decrypt(tenant.getEncryptedDbPassword());
        String jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(tenant.getDbHost(), tenant.getDbPort(), tenant.getDbName());

        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(jdbcUrl);
        hikariConfig.setUsername(tenant.getDbUsername());
        hikariConfig.setPassword(password);
        // This pool is cached per tenant for the life of the JVM (never evicted), so an unbounded
        // default (10 idle connections, never trimmed) multiplies by every tenant ever accessed —
        // see DataSourceConfig.buildDataSource() for why these limits matter here. 10, not 5: up to
        // 4 background jobs (AsyncConfig) run beside the people working on screens.
        hikariConfig.setMaximumPoolSize(10);
        hikariConfig.setMinimumIdle(1);
        hikariConfig.setIdleTimeout(60_000);

        return new HikariDataSource(hikariConfig);
    }
}
