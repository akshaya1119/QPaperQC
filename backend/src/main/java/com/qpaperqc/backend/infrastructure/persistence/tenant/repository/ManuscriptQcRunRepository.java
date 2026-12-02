package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ManuscriptQcRunRepository extends JpaRepository<ManuscriptQcRun, UUID> {

    /** Append-only runs — the latest one is always what the screen shows, mirroring
     * {@code getLatestExtractionRecord()}'s pattern for extraction. */
    Optional<ManuscriptQcRun> findTopByTransactionIdOrderByExecutedAtDesc(String transactionId);
}
