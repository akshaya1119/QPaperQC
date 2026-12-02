package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeNameMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ExamTypeNameMasterRepository extends JpaRepository<ExamTypeNameMaster, UUID> {

    Optional<ExamTypeNameMaster> findByName(String name);
}
