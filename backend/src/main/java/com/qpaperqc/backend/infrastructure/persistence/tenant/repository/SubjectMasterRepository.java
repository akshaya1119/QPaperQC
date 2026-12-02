package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubjectMasterRepository extends JpaRepository<SubjectMaster, UUID> {

    @Query("SELECT s FROM SubjectMaster s ORDER BY s.subjectName ASC")
    List<SubjectMaster> findAllOrderByName();

    Optional<SubjectMaster> findBySubjectNameIgnoreCase(String subjectName);
}
