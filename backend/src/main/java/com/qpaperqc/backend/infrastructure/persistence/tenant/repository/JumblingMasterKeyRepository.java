package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMasterKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JumblingMasterKeyRepository extends JpaRepository<JumblingMasterKey, UUID> {

    Optional<JumblingMasterKey> findTopByTransactionIdOrderByUploadedAtDesc(String transactionId);
}
