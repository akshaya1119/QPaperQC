package com.qpaperqc.backend.web.dto;

import com.qpaperqc.backend.application.idml.CoverPageDesign;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CoverPageApiDtos {

    private CoverPageApiDtos() {
    }

    public record CoverTemplateRequest(String name, CoverPageDesign design) {
    }

    public record CoverTemplateResponse(
            UUID id,
            String name,
            CoverPageDesign design,
            String createdBy,
            String updatedBy,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record CoverPageCountsRequest(int frontCoverPageCount, int backCoverPageCount) {
    }

    public record ManuscriptCoverRequest(
            UUID templateId,
            boolean includeFrontCover,
            boolean includeBackCover,
            CoverPageDesign design
    ) {
    }

    public record ManuscriptCoverResponse(
            String transactionId,
            boolean saved,
            UUID templateId,
            boolean includeFrontCover,
            boolean includeBackCover,
            CoverPageDesign design,
            String updatedBy,
            OffsetDateTime updatedAt
    ) {
    }

    public record VariableChangeDto(String field, String oldValue, String newValue) {
    }

    public record CoverVariablesResponse(
            String transactionId,
            String code,
            String manuscriptName,
            String groupName,
            String programCode,
            String programName,
            String subjectName,
            String examTypeName,
            String sessionName,
            Integer durationMinutes,
            Integer questionCount,
            Map<String, String> tokens
    ) {
    }

    public record SavedCatchCoverSummary(
            String transactionId,
            String code,
            String manuscriptName,
            String groupName,
            String subjectName,
            String paperCode,
            String series,
            boolean bilingual,
            boolean includeFrontCover,
            boolean includeBackCover,
            String updatedBy,
            OffsetDateTime updatedAt
    ) {
    }

    public record CoverImportFileResponse(
            CoverPageDesign design,
            boolean includeFrontCover,
            boolean includeBackCover,
            String sourceType,
            int pageCount,
            boolean detectedBilingual,
            int frontFieldsExtracted,
            int backFieldsExtracted,
            List<String> warnings,
            List<VariableChangeDto> variableChanges
    ) {
    }

    public record CoverAdaptResponse(
            CoverPageDesign design,
            String sourceLabel,
            String sourceTransactionId,
            UUID templateId,
            boolean includeFrontCover,
            boolean includeBackCover,
            List<VariableChangeDto> variableChanges
    ) {
    }
}
