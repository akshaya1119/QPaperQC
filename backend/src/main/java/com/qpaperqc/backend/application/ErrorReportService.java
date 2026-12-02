package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ErrorReportManuscriptSummaryProjection;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ErrorReportRowProjection;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ErrorReportSeverityCountProjection;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reports → "Error Report" — read-only, backed entirely by {@link ManuscriptQcErrorRepository}'s joined queries. */
@Service
public class ErrorReportService {

    private final ManuscriptQcErrorRepository errorRepository;

    public ErrorReportService(ManuscriptQcErrorRepository errorRepository) {
        this.errorRepository = errorRepository;
    }

    public List<ErrorReportRowProjection> search(UUID programId, UUID subjectId, String fileName,
                                                  OffsetDateTime runFromDate, OffsetDateTime runToDate,
                                                  String transactionId) {
        return errorRepository.searchLatestRunErrors(
                programId, subjectId, blankToNull(fileName), runFromDate, runToDate, blankToNull(transactionId));
    }

    /** One row per matching manuscript, each with its severity breakdown merged in from a second,
     * separately-grouped query rather than one combined query — see {@link ErrorReportSeverityCountProjection}. */
    public List<ErrorReportManuscriptSummary> searchManuscriptSummaries(UUID programId, UUID subjectId, String fileName,
                                                                         OffsetDateTime runFromDate, OffsetDateTime runToDate) {
        List<ErrorReportManuscriptSummaryProjection> summaries =
                errorRepository.searchManuscriptSummaries(programId, subjectId, blankToNull(fileName), runFromDate, runToDate);
        List<ErrorReportSeverityCountProjection> severityCounts =
                errorRepository.searchSeverityCounts(programId, subjectId, blankToNull(fileName), runFromDate, runToDate);

        Map<String, List<ErrorReportManuscriptSummary.SeverityCount>> bySeverityPerTransaction = new LinkedHashMap<>();
        for (ErrorReportSeverityCountProjection sc : severityCounts) {
            bySeverityPerTransaction
                    .computeIfAbsent(sc.getTransactionId(), id -> new ArrayList<>())
                    .add(new ErrorReportManuscriptSummary.SeverityCount(sc.getSeverity(), sc.getCount()));
        }

        return summaries.stream()
                .map(s -> new ErrorReportManuscriptSummary(
                        s.getTransactionId(), s.getProgramName(), s.getSubjectName(), s.getOriginalFileName(), s.getCode(),
                        s.getRunExecutedAt(), s.getErrorCount(),
                        bySeverityPerTransaction.getOrDefault(s.getTransactionId(), List.of())))
                .toList();
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }
}
