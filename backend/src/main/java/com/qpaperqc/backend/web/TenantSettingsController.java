package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.TenantApiKeyService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SystemSettingsMasterRepository;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.ApiKeyGeneratedResponse;
import com.qpaperqc.backend.web.dto.ApiKeyResponse;
import com.qpaperqc.backend.web.dto.SettingResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tenant/settings")
public class TenantSettingsController {

    private final SystemSettingsMasterRepository settingsRepository;
    private final TenantApiKeyService tenantApiKeyService;

    public TenantSettingsController(SystemSettingsMasterRepository settingsRepository,
                                     TenantApiKeyService tenantApiKeyService) {
        this.settingsRepository = settingsRepository;
        this.tenantApiKeyService = tenantApiKeyService;
    }

    @GetMapping
    public List<SettingResponse> list() {
        return settingsRepository.findAll().stream()
                .map(s -> new SettingResponse(s.getSettingMasterId(), s.getSettingKey(), s.getVersionNumber(), s.getSettingValue()))
                .toList();
    }

    /** Lists API keys for the current tenant — metadata only, never the plaintext or hash. */
    @GetMapping("/api-keys")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public List<ApiKeyResponse> listApiKeys() {
        return tenantApiKeyService.list(TenantContext.get()).stream()
                .map(k -> new ApiKeyResponse(k.getApiKeyId(), k.getLabel(), k.isActive(), k.getCreatedAt()))
                .toList();
    }

    /** Generates a new API key for the current tenant's manuscript-receiving integration — shown once. */
    @PostMapping("/api-keys")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ApiKeyGeneratedResponse generateApiKey(@RequestParam(required = false) String label) {
        String effectiveLabel = (label == null || label.isBlank()) ? "Manuscript Receiving Integration" : label;
        String plaintext = tenantApiKeyService.generate(TenantContext.get(), effectiveLabel);
        return new ApiKeyGeneratedResponse(plaintext, effectiveLabel);
    }
}
