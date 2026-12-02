package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.GroupMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GroupMasterRepository extends JpaRepository<GroupMaster, UUID> {

    Optional<GroupMaster> findByGroupCode(String groupCode);
}
