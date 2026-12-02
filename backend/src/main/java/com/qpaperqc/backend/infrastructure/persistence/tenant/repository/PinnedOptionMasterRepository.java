package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PinnedOptionMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PinnedOptionMasterRepository extends JpaRepository<PinnedOptionMaster, UUID> {
}
