package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PageCountMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PageCountMasterRepository extends JpaRepository<PageCountMaster, UUID> {

    /** The lookup the Export-to-InDesign/jumbling pipeline will call for its page-count budget. */
    Optional<PageCountMaster> findByNumberOfQuestionsAndPaperType(Integer numberOfQuestions, String paperType);
}
