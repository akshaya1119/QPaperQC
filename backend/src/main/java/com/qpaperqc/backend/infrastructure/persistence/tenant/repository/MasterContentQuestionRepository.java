package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MasterContentQuestionRepository extends JpaRepository<MasterContentQuestion, UUID> {

    List<MasterContentQuestion> findByBatchIdOrderBySequenceIndexAsc(UUID batchId);

    long countByBatchId(UUID batchId);
}
