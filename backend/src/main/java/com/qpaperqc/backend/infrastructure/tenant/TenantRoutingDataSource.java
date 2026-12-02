package com.qpaperqc.backend.infrastructure.tenant;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

import javax.sql.DataSource;

public class TenantRoutingDataSource extends AbstractRoutingDataSource {

    private final TenantDataSourceRegistry registry;

    public TenantRoutingDataSource(TenantDataSourceRegistry registry) {
        this.registry = registry;
    }

    @Override
    protected DataSource determineTargetDataSource() {
        return registry.dataSourceFor(TenantContext.get());
    }

    @Override
    protected Object determineCurrentLookupKey() {
        return TenantContext.get();
    }
}
