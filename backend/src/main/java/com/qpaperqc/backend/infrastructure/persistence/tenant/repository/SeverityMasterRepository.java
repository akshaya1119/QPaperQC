package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SeverityMaster;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface SeverityMasterRepository extends JpaRepository<SeverityMaster, UUID> {

    @Query("SELECT s FROM SeverityMaster s ORDER BY s.rank ASC")
    List<SeverityMaster> findAllOrderByRank();
}
