package com.qpaperqc.backend.infrastructure.persistence.control.repository;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.UserPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserPreferenceRepository extends JpaRepository<UserPreference, UUID> {

    Optional<UserPreference> findByUser_UserId(UUID userId);
}
