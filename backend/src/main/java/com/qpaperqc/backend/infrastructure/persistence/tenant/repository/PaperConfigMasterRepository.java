package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PaperConfigMasterRepository extends JpaRepository<PaperConfigMaster, UUID> {

    Optional<PaperConfigMaster> findByCode(String code);
}
