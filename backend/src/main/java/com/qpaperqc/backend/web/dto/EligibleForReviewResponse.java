package com.qpaperqc.backend.web.dto;

public record EligibleForReviewResponse(
        String transactionId,
        String programName,
        String subjectName,
        String code,
        String manuscriptName,
        /** Question numbers that look missing (Paper QC) — null if nothing was extracted. */
        Integer missingQuestions,
        /** Why Question QC can't be done yet (Paper QC → Error Processing → Question QC) — null when it can. */
        String questionQcBlockedReason,
        /** Who has the manuscript open in Paper QC or Question QC right now — null when nobody. */
        String qcOpenBy,
        String qcOpenScreen,
        java.time.Instant qcOpenSince,
        /** When Question QC was completed (the manuscript went to Master Content) — null until then. */
        java.time.OffsetDateTime qcDoneAt
) {
}
