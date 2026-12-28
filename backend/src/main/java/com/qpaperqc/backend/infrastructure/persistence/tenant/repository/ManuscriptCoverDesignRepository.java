package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptCoverDesign;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ManuscriptCoverDesignRepository extends JpaRepository<ManuscriptCoverDesign, UUID> {

    Optional<ManuscriptCoverDesign> findByTransactionId(String transactionId);

    List<ManuscriptCoverDesign> findAllByOrderByUpdatedAtDesc();

    void deleteByTransactionId(String transactionId);
}
