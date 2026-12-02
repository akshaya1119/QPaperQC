package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JumblingRunRepository extends JpaRepository<JumblingRun, UUID> {

    Optional<JumblingRun> findTopByTransactionIdOrderByGeneratedAtDesc(String transactionId);
}
