package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MasterContentBatchRepository extends JpaRepository<MasterContentBatch, UUID> {

    /** Append-only batches — the latest one per manuscript is what every reader uses, mirroring
     * {@code ManuscriptQcRunRepository.findTopByTransactionIdOrderByExecutedAtDesc}. */
    Optional<MasterContentBatch> findTopByTransactionIdOrderByTransferredAtDesc(String transactionId);

    /** Each manuscript's latest transfer time, for many manuscripts in one query. */
    @Query("select b.transactionId as transactionId, max(b.transferredAt) as transferredAt from MasterContentBatch b"
            + " where b.transactionId in :ids group by b.transactionId")
    List<LastTransfer> findLastTransfers(@Param("ids") Collection<String> ids);

    interface LastTransfer {
        String getTransactionId();

        OffsetDateTime getTransferredAt();
    }
}
