package com.qpaperqc.backend.infrastructure.persistence.control.repository;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.AuthAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AuthAuditLogRepository extends JpaRepository<AuthAuditLog, UUID> {
}
