package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IdmlImportBatchRepository extends JpaRepository<IdmlImportBatch, UUID> {

    Optional<IdmlImportBatch> findTopByTransactionIdOrderByImportedAtDesc(String transactionId);
}
