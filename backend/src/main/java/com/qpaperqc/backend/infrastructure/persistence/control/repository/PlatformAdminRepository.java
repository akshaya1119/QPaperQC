package com.qpaperqc.backend.infrastructure.persistence.control.repository;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.PlatformAdmin;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PlatformAdminRepository extends JpaRepository<PlatformAdmin, UUID> {

    Optional<PlatformAdmin> findByUsername(String username);
}
