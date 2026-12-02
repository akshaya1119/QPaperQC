package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ExamTypeMasterRepository extends JpaRepository<ExamTypeMaster, UUID> {

    Optional<ExamTypeMaster> findByExamTypeName(String examTypeName);
}
