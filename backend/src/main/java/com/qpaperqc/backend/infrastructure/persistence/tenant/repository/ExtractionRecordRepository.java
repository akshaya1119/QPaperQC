package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExtractionRecordRepository extends JpaRepository<ExtractionRecord, UUID> {

    List<ExtractionRecord> findByTransactionIdOrderByCreatedAtDesc(String transactionId);
}
