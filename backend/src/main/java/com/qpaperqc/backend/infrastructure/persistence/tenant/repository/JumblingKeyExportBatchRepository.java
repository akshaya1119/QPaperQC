package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingKeyExportBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JumblingKeyExportBatchRepository extends JpaRepository<JumblingKeyExportBatch, UUID> {
}
