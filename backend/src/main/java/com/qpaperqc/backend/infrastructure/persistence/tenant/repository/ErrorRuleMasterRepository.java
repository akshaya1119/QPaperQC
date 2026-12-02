package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ErrorRuleMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ErrorRuleMasterRepository extends JpaRepository<ErrorRuleMaster, UUID> {

    /** Ordered by the Administrator-defined {@code display_order} — lets the catalog's presentation
     * order (e.g. on the Error Processing screen) be deliberately customized, rather than always
     * falling back to alphabetical. */
    List<ErrorRuleMaster> findAllByOrderByDisplayOrderAsc();

    Optional<ErrorRuleMaster> findByDisplayOrder(Integer displayOrder);
}
