package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingExportCopy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JumblingExportCopyRepository extends JpaRepository<JumblingExportCopy, UUID> {
}
