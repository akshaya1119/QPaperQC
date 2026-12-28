package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.CoverPageTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CoverPageTemplateRepository extends JpaRepository<CoverPageTemplate, UUID> {

    List<CoverPageTemplate> findAllByOrderByUpdatedAtDesc();

    Optional<CoverPageTemplate> findByNameIgnoreCase(String name);
}
