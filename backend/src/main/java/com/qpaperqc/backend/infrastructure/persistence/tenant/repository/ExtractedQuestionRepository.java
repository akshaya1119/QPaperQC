package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExtractedQuestionRepository extends JpaRepository<ExtractedQuestion, UUID> {

    List<ExtractedQuestion> findByExtractionRecord_IdOrderBySequenceIndexAsc(UUID extractionRecordId);
}
