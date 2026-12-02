package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import java.time.Instant;

/**
 * Interface-based projection for the Error Report's joined, cross-entity query — no single JPA
 * entity maps this shape, so {@link ManuscriptQcErrorRepository} returns this instead. Getter
 * names must match the native query's column aliases exactly (case-insensitive).
 *
 * <p>{@code getRunExecutedAt} is {@link Instant}, not {@code OffsetDateTime} — the native driver
 * hands back a {@code timestamptz} column as {@code Instant}, and Spring Data's projection proxy
 * has no converter to coerce that into a different temporal type on the fly (unlike a DTO/record
 * constructor, which Jackson/Spring can convert into). The controller converts to
 * {@code OffsetDateTime} when building the response.
 */
public interface ErrorReportRowProjection {

    String getTransactionId();

    String getProgramName();

    String getSubjectName();

    String getOriginalFileName();

    String getCode();

    Instant getRunExecutedAt();

    String getRuleName();

    String getCategory();

    String getSeverity();

    String getQuestionNumber();

    String getLanguage();

    String getDescription();

    String getDetectedText();

    String getSuggestedCorrection();

    String getStatus();

    /** Null for a document-level error (no single question it's about) or if extraction couldn't
     * determine the page — lets the Error Report's document viewer jump to the right page. */
    Integer getPageNumber();
}
