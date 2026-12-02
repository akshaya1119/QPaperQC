package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingExportBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JumblingExportBatchRepository extends JpaRepository<JumblingExportBatch, UUID> {

    Optional<JumblingExportBatch> findTopByRunTransactionIdOrderByExportedAtDesc(String transactionId);
}
