package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.Tenant;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.TenantStatus;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.TenantRepository;
import com.qpaperqc.backend.infrastructure.security.CryptoService;
import com.qpaperqc.backend.infrastructure.tenant.TenantSchemaMigrator;
import com.qpaperqc.backend.web.dto.CreateTenantRequest;
import com.qpaperqc.backend.web.dto.UpdateTenantRequest;
import org.springframework.stereotype.Service;

import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class TenantProvisioningService {

    private final TenantRepository tenantRepository;
    private final CryptoService cryptoService;
    private final TenantSchemaMigrator migrator;

    public TenantProvisioningService(TenantRepository tenantRepository, CryptoService cryptoService,
                                      TenantSchemaMigrator migrator) {
        this.tenantRepository = tenantRepository;
        this.cryptoService = cryptoService;
        this.migrator = migrator;
    }

    public Tenant provision(CreateTenantRequest request) {
        migrator.migrate(request.dbHost(), request.dbPort(), request.dbName(), request.dbUsername(), request.dbPassword());

        Tenant tenant = new Tenant();
        tenant.setTenantName(request.tenantName());
        tenant.setDbHost(request.dbHost());
        tenant.setDbPort(request.dbPort());
        tenant.setDbName(request.dbName());
        tenant.setDbUsername(request.dbUsername());
        tenant.setEncryptedDbPassword(cryptoService.encrypt(request.dbPassword()));
        tenant.setStartDate(request.startDate());
        tenant.setEndDate(request.endDate());
        tenant.setStatus(TenantStatus.ACTIVE);

        Tenant saved = tenantRepository.save(tenant);
        // created_at is DB-generated (not insertable) — reload to reflect it in the response.
        return tenantRepository.findById(saved.getTenantId()).orElseThrow();
    }

    /**
     * Updates only the Tenant Master business fields (name, subscription window, status) —
     * never the database connection details, which are set once at provisioning time.
     */
    public Tenant update(UUID id, UpdateTenantRequest request) {
        Tenant tenant = tenantRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Tenant not found: " + id));

        tenant.setTenantName(request.tenantName());
        tenant.setStartDate(request.startDate());
        tenant.setEndDate(request.endDate());
        tenant.setStatus(TenantStatus.valueOf(request.status()));

        return tenantRepository.save(tenant);
    }
}
