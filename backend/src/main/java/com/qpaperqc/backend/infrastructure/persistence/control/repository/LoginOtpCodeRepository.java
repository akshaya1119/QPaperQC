package com.qpaperqc.backend.infrastructure.persistence.control.repository;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.LoginOtpCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LoginOtpCodeRepository extends JpaRepository<LoginOtpCode, UUID> {

    List<LoginOtpCode> findByUser_UserIdAndUsedFalse(UUID userId);
}
