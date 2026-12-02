package com.qpaperqc.backend.infrastructure.persistence.control.repository;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.TenantApiKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantApiKeyRepository extends JpaRepository<TenantApiKey, UUID> {

    Optional<TenantApiKey> findByKeyHashAndActiveTrue(String keyHash);

    List<TenantApiKey> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
