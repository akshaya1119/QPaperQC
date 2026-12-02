package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JumblingMasterRepository extends JpaRepository<JumblingMaster, UUID> {

    /** The settings row (the table holds one). */
    Optional<JumblingMaster> findFirstByOrderByCreatedAtAsc();
}
