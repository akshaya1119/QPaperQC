package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProgramMasterRepository extends JpaRepository<ProgramMaster, UUID> {

    Optional<ProgramMaster> findByProgramCode(String programCode);
}
