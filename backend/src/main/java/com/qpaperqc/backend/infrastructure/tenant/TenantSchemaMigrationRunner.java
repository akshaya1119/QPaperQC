package com.qpaperqc.backend.infrastructure.tenant;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.Tenant;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.TenantRepository;
import com.qpaperqc.backend.infrastructure.security.CryptoService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class TenantSchemaMigrationRunner implements ApplicationRunner {

    private final TenantRepository tenantRepository;
    private final CryptoService cryptoService;
    private final TenantSchemaMigrator migrator;

    public TenantSchemaMigrationRunner(TenantRepository tenantRepository, CryptoService cryptoService,
                                        TenantSchemaMigrator migrator) {
        this.tenantRepository = tenantRepository;
        this.cryptoService = cryptoService;
        this.migrator = migrator;
    }

    @Override
    public void run(ApplicationArguments args) {
        // Every registered tenant is migrated regardless of status — a suspended/inactive
        // tenant's schema should still stay current so reactivating it is instant, not a
        // separate manual migration step.
        for (Tenant tenant : tenantRepository.findAll()) {
            String password = cryptoService.decrypt(tenant.getEncryptedDbPassword());
            migrator.migrate(tenant.getDbHost(), tenant.getDbPort(), tenant.getDbName(), tenant.getDbUsername(), password);
        }
    }
}
