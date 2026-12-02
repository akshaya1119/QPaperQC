package com.qpaperqc.backend.infrastructure.persistence.control.repository;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByUsername(String username);

    // The users table lives in the shared control DB (not tenant-routed), so every
    // tenant-scoped query here must filter explicitly — there is no datasource-level
    // isolation to fall back on the way there is for tenant business data.
    List<User> findAllByTenant_TenantId(UUID tenantId);

    Optional<User> findByUserIdAndTenant_TenantId(UUID userId, UUID tenantId);
}
