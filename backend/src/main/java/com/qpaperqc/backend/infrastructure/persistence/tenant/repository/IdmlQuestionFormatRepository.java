package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlQuestionFormat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface IdmlQuestionFormatRepository extends JpaRepository<IdmlQuestionFormat, UUID> {

    List<IdmlQuestionFormat> findByTransactionId(String transactionId);

    @Modifying
    @Query("delete from IdmlQuestionFormat f where f.transactionId = :transactionId")
    void deleteByTransactionId(String transactionId);
}
