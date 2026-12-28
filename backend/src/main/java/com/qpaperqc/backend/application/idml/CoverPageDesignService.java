package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.idml.CoverPageFileImporter.ImportResult;
import com.qpaperqc.backend.application.idml.CoverPageFileImporter.ImportTarget;
import com.qpaperqc.backend.application.idml.CoverPageVariableResolver.AdaptResult;
import com.qpaperqc.backend.application.idml.CoverPageVariableResolver.CatchVariables;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.CoverPageTemplate;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.GroupMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptCoverDesign;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SessionMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.CoverPageTemplateRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExamTypeMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.GroupMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptCoverDesignRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SessionMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverAdaptResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverImportFileResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverPageCountsRequest;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverTemplateRequest;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverTemplateResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverVariablesResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.ManuscriptCoverRequest;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.ManuscriptCoverResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.SavedCatchCoverSummary;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.VariableChangeDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * Persists reusable booklet cover page templates and per-manuscript cover designs (stored as JSON),
 * imports editable designs from PDF/IDML files, adapts saved designs across catches with automatic
 * variable substitution, and supplies resolved front/back cover designs to {@link IdmlExportService}.
 */
@Service
public class CoverPageDesignService {

    private final CoverPageTemplateRepository templateRepository;
    private final ManuscriptCoverDesignRepository manuscriptCoverRepository;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final ProgramMasterRepository programRepository;
    private final SubjectMasterRepository subjectRepository;
    private final GroupMasterRepository groupRepository;
    private final ExamTypeMasterRepository examTypeRepository;
    private final SessionMasterRepository sessionRepository;
    private final CoverPageFileImporter fileImporter;
    private final ObjectMapper objectMapper;

    public CoverPageDesignService(CoverPageTemplateRepository templateRepository,
                                  ManuscriptCoverDesignRepository manuscriptCoverRepository,
                                  ManuscriptProcessingTransactionRepository transactionRepository,
                                  ProgramMasterRepository programRepository,
                                  SubjectMasterRepository subjectRepository,
                                  GroupMasterRepository groupRepository,
                                  ExamTypeMasterRepository examTypeRepository,
                                  SessionMasterRepository sessionRepository,
                                  CoverPageFileImporter fileImporter,
                                  ObjectMapper objectMapper) {
        this.templateRepository = templateRepository;
        this.manuscriptCoverRepository = manuscriptCoverRepository;
        this.transactionRepository = transactionRepository;
        this.programRepository = programRepository;
        this.subjectRepository = subjectRepository;
        this.groupRepository = groupRepository;
        this.examTypeRepository = examTypeRepository;
        this.sessionRepository = sessionRepository;
        this.fileImporter = fileImporter;
        this.objectMapper = objectMapper;
    }

    /** Resolved cover payload handed to {@link IdmlTemplateGenerator} during export. */
    public record ResolvedCoverPages(boolean includeFront, boolean includeBack, CoverPageDesign design) {
        public boolean hasAny() {
            return design != null && ((includeFront && !frontPageItems().isEmpty()) || (includeBack && !backPageItems().isEmpty()));
        }

        public List<CoverPageItem> frontPageItems() {
            if (!includeFront || design == null) {
                return List.of();
            }
            CoverPageDesign norm = design.normalized();
            int count = norm.frontCoverPageCount() != null ? Math.max(0, norm.frontCoverPageCount()) : 1;
            return count == 0 ? List.of() : norm.effectiveFrontPages(count);
        }

        public List<CoverPageItem> backPageItems() {
            if (!includeBack || design == null) {
                return List.of();
            }
            CoverPageDesign norm = design.normalized();
            int count = norm.backCoverPageCount() != null ? Math.max(0, norm.backCoverPageCount()) : 1;
            return count == 0 ? List.of() : norm.effectiveBackPages(count);
        }
    }

    @Transactional(readOnly = true)
    public List<CoverTemplateResponse> listTemplates() {
        return templateRepository.findAllByOrderByUpdatedAtDesc().stream()
                .map(this::toTemplateResponse)
                .toList();
    }

    @Transactional
    public CoverTemplateResponse createTemplate(CoverTemplateRequest request, String actor) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Template name is required");
        }
        String name = request.name().trim();
        if (templateRepository.findByNameIgnoreCase(name).isPresent()) {
            throw new IllegalStateException("A cover template named \"" + name + "\" already exists");
        }
        CoverPageTemplate entity = new CoverPageTemplate();
        entity.setName(name);
        entity.setDesignJson(writeJson(normalizeOrDefault(request.design())));
        entity.setCreatedBy(actor);
        entity.setUpdatedBy(actor);
        entity.setUpdatedAt(OffsetDateTime.now());
        return toTemplateResponse(templateRepository.save(entity));
    }

    @Transactional
    public CoverTemplateResponse updateTemplate(UUID id, CoverTemplateRequest request, String actor) {
        CoverPageTemplate entity = templateRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Cover template not found"));
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Template name is required");
        }
        String name = request.name().trim();
        templateRepository.findByNameIgnoreCase(name)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new IllegalStateException("A cover template named \"" + name + "\" already exists");
                });
        entity.setName(name);
        entity.setDesignJson(writeJson(normalizeOrDefault(request.design())));
        entity.setUpdatedBy(actor);
        entity.setUpdatedAt(OffsetDateTime.now());
        return toTemplateResponse(templateRepository.save(entity));
    }

    @Transactional
    public void deleteTemplate(UUID id) {
        if (!templateRepository.existsById(id)) {
            throw new NoSuchElementException("Cover template not found");
        }
        templateRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public ManuscriptCoverResponse getManuscriptCover(String transactionId) {
        Optional<ManuscriptCoverDesign> existing = manuscriptCoverRepository.findByTransactionId(transactionId);
        if (existing.isPresent()) {
            ManuscriptCoverDesign entity = existing.get();
            CoverPageDesign loaded = applyStoredCounts(entity, readJson(entity.getDesignJson()));
            return new ManuscriptCoverResponse(
                    entity.getTransactionId(),
                    true,
                    entity.getTemplateId(),
                    entity.isIncludeFrontCover(),
                    entity.isIncludeBackCover(),
                    loaded,
                    entity.getUpdatedBy(),
                    entity.getUpdatedAt()
            );
        }
        CatchVariables vars = loadCatchVariables(transactionId);
        String paperCode = vars != null && !vars.paperCode().isBlank() ? vars.paperCode() : "280101";
        String examTitle = vars != null && !vars.examTitleDefault().isBlank()
                ? vars.examTitleDefault()
                : "B.Sc./B.Com. II Semester Examination";
        String subject = vars != null && !vars.subjectSubtitleDefault().isBlank()
                ? vars.subjectSubtitleDefault()
                : "(First Aid and Health)";
        CoverPageDesign starter = CoverPageDesign.defaultBooklet(paperCode, examTitle, subject);
        if (vars != null && vars.durationMinutes() != null && vars.durationMinutes() > 0) {
            starter = new CoverPageDesign(
                    starter.bilingual(), starter.showQrCode(), starter.paperCode(),
                    starter.bookletNumberLabel(), starter.bookletNumber(), starter.showWatermark(),
                    starter.examTitle(), starter.courseTitle(), starter.subjectSubtitle(),
                    starter.seriesLabel(), starter.series(), starter.availableSeries(),
                    vars.formattedTimeEn(), vars.formattedTimeHi(),
                    starter.maxMarksEn(), starter.maxMarksHi(),
                    starter.invigilatorLabelEn(), starter.invigilatorLabelHi(),
                    starter.candidateHeadingEn(), starter.candidateHeadingHi(),
                    starter.candidateFields(), starter.frontInstructionsTitleEn(), starter.frontInstructionsTitleHi(),
                    starter.frontInstructions(), starter.frontFooterNoteEn(), starter.frontFooterNoteHi(),
                    starter.frontCustomBlocks(), starter.backShowQrCode(),
                    starter.backInstructionsTitleEn(), starter.backInstructionsTitleHi(),
                    starter.backInstructionsBeforeExample(), starter.showOmrExample(),
                    starter.omrExampleTitleEn(), starter.omrExampleTitleHi(),
                    starter.omrExampleNoteEn(), starter.omrExampleNoteHi(),
                    starter.backInstructionsAfterExample(), starter.backCustomBlocks(),
                    starter.seriesOverrides()
            );
        }
        return new ManuscriptCoverResponse(
                transactionId,
                false,
                null,
                true,
                true,
                starter,
                null,
                null
        );
    }

    @Transactional(readOnly = true)
    public CoverVariablesResponse getCatchVariables(String transactionId) {
        CatchVariables vars = loadCatchVariables(transactionId);
        if (vars == null) {
            return new CoverVariablesResponse(
                    transactionId, "", "", "", "", "", "", "", "", null, null,
                    new CatchVariables(transactionId, "", "", "", "", "", "", "", "", null, null, "").asTokenMap()
            );
        }
        return new CoverVariablesResponse(
                vars.transactionId(),
                vars.code(),
                vars.manuscriptName(),
                vars.groupName(),
                vars.programCode(),
                vars.programName(),
                vars.subjectName(),
                vars.examTypeName(),
                vars.sessionName(),
                vars.durationMinutes(),
                vars.questionCount(),
                vars.asTokenMap()
        );
    }

    @Transactional(readOnly = true)
    public List<SavedCatchCoverSummary> listSavedCatchDesigns(String excludeTransactionId) {
        return manuscriptCoverRepository.findAllByOrderByUpdatedAtDesc().stream()
                .filter(e -> excludeTransactionId == null || !e.getTransactionId().equals(excludeTransactionId))
                .map(e -> {
                    CoverPageDesign design = readJson(e.getDesignJson());
                    CatchVariables vars = loadCatchVariables(e.getTransactionId());
                    return new SavedCatchCoverSummary(
                            e.getTransactionId(),
                            vars != null ? vars.code() : "",
                            vars != null ? vars.manuscriptName() : e.getTransactionId(),
                            vars != null ? vars.groupName() : "",
                            vars != null ? vars.subjectName() : "",
                            design.paperCode(),
                            design.series(),
                            design.bilingual(),
                            e.isIncludeFrontCover(),
                            e.isIncludeBackCover(),
                            e.getUpdatedBy(),
                            e.getUpdatedAt()
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public CoverImportFileResponse importCoverFromFile(String transactionId, MultipartFile file,
                                                       String target, boolean applyVariables) {
        return importCoverFromFile(transactionId, file, target, applyVariables, -1, -1, false);
    }

    @Transactional(readOnly = true)
    public CoverImportFileResponse importCoverFromFile(String transactionId, MultipartFile file,
                                                       String target, boolean applyVariables,
                                                       int expectedFrontCount, int expectedBackCount,
                                                       boolean exactLayout) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a PDF or IDML file to import.");
        }
        CoverPageDesign base = manuscriptCoverRepository.findByTransactionId(transactionId)
                .map(e -> applyStoredCounts(e, readJson(e.getDesignJson())))
                .orElseGet(() -> getManuscriptCover(transactionId).design());
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not read uploaded file: " + ex.getMessage());
        }
        ImportResult parsed;
        try {
            parsed = fileImporter.importFile(bytes, file.getOriginalFilename(), ImportTarget.parse(target), base,
                    expectedFrontCount, expectedBackCount, exactLayout);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to parse file: " + ex.getMessage());
        }

        CoverPageDesign finalDesign = parsed.design();
        List<VariableChangeDto> varChanges = List.of();
        if (applyVariables && !exactLayout) {
            CatchVariables targetVars = loadCatchVariables(transactionId);
            if (targetVars != null) {
                AdaptResult adapted = CoverPageVariableResolver.adaptForCatch(parsed.design(), null, targetVars);
                finalDesign = adapted.design();
                varChanges = adapted.changes().stream()
                        .map(c -> new VariableChangeDto(c.field(), c.oldValue(), c.newValue()))
                        .toList();
            }
        }

        return new CoverImportFileResponse(
                finalDesign,
                parsed.includeFrontCover(),
                parsed.includeBackCover(),
                parsed.sourceType(),
                parsed.pageCount(),
                parsed.detectedBilingual(),
                parsed.frontFieldsExtracted(),
                parsed.backFieldsExtracted(),
                parsed.warnings(),
                varChanges
        );
    }

    @Transactional
    public ManuscriptCoverResponse savePageCounts(String transactionId, CoverPageCountsRequest request, String actor) {
        if (request == null) {
            throw new IllegalArgumentException("Page counts payload is required");
        }
        int f = Math.max(0, Math.min(20, request.frontCoverPageCount()));
        int b = Math.max(0, Math.min(20, request.backCoverPageCount()));

        ManuscriptCoverDesign entity = manuscriptCoverRepository.findByTransactionId(transactionId)
                .orElseGet(() -> {
                    ManuscriptCoverDesign created = new ManuscriptCoverDesign();
                    created.setTransactionId(transactionId);
                    return created;
                });
        CoverPageDesign current = entity.getDesignJson() != null && !entity.getDesignJson().isBlank()
                ? readJson(entity.getDesignJson())
                : getManuscriptCover(transactionId).design();
        CoverPageDesign resized = withCounts(current, f, b);

        entity.setFrontCoverPageCount(f);
        entity.setBackCoverPageCount(b);
        entity.setIncludeFrontCover(f > 0);
        entity.setIncludeBackCover(b > 0);
        entity.setDesignJson(writeJson(resized));
        entity.setUpdatedBy(actor);
        entity.setUpdatedAt(OffsetDateTime.now());
        ManuscriptCoverDesign saved = manuscriptCoverRepository.save(entity);
        return new ManuscriptCoverResponse(
                saved.getTransactionId(),
                true,
                saved.getTemplateId(),
                saved.isIncludeFrontCover(),
                saved.isIncludeBackCover(),
                applyStoredCounts(saved, readJson(saved.getDesignJson())),
                saved.getUpdatedBy(),
                saved.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public CoverAdaptResponse applyTemplateForCatch(String transactionId, UUID templateId) {
        CoverPageTemplate tpl = templateRepository.findById(templateId)
                .orElseThrow(() -> new NoSuchElementException("Cover template not found"));
        CoverPageDesign rawDesign = readJson(tpl.getDesignJson());
        CatchVariables targetVars = loadCatchVariables(transactionId);
        // Infer a minimal source context from the template's own stored concrete values
        CatchVariables inferredSource = new CatchVariables(
                "",
                rawDesign.paperCode(),
                "",
                "",
                "",
                "",
                unwrapParens(rawDesign.subjectSubtitle()),
                "",
                "",
                null,
                null,
                rawDesign.bilingual() ? "BILINGUAL" : "ENGLISH"
        );
        AdaptResult adapted = CoverPageVariableResolver.adaptForCatch(rawDesign, inferredSource, targetVars);
        return new CoverAdaptResponse(
                adapted.design(),
                tpl.getName(),
                null,
                tpl.getId(),
                true,
                true,
                adapted.changes().stream()
                        .map(c -> new VariableChangeDto(c.field(), c.oldValue(), c.newValue()))
                        .toList()
        );
    }

    @Transactional(readOnly = true)
    public CoverAdaptResponse importFromCatch(String transactionId, String sourceTransactionId) {
        ManuscriptCoverDesign sourceEntity = manuscriptCoverRepository.findByTransactionId(sourceTransactionId)
                .orElseThrow(() -> new NoSuchElementException("No saved cover design found for catch \"" + sourceTransactionId + "\""));
        CoverPageDesign rawDesign = readJson(sourceEntity.getDesignJson());
        CatchVariables sourceVars = loadCatchVariables(sourceTransactionId);
        CatchVariables targetVars = loadCatchVariables(transactionId);
        AdaptResult adapted = CoverPageVariableResolver.adaptForCatch(rawDesign, sourceVars, targetVars);
        String label = sourceVars != null && !sourceVars.paperCode().isBlank()
                ? sourceVars.paperCode() + (sourceVars.manuscriptName() != null && !sourceVars.manuscriptName().isBlank()
                ? " · " + sourceVars.manuscriptName() : "")
                : sourceTransactionId;
        return new CoverAdaptResponse(
                adapted.design(),
                label,
                sourceTransactionId,
                sourceEntity.getTemplateId(),
                sourceEntity.isIncludeFrontCover(),
                sourceEntity.isIncludeBackCover(),
                adapted.changes().stream()
                        .map(c -> new VariableChangeDto(c.field(), c.oldValue(), c.newValue()))
                        .toList()
        );
    }

    @Transactional
    public ManuscriptCoverResponse saveManuscriptCover(String transactionId, ManuscriptCoverRequest request, String actor) {
        if (request == null) {
            throw new IllegalArgumentException("Cover design payload is required");
        }
        if (request.templateId() != null && !templateRepository.existsById(request.templateId())) {
            throw new NoSuchElementException("Selected cover template not found");
        }
        ManuscriptCoverDesign entity = manuscriptCoverRepository.findByTransactionId(transactionId)
                .orElseGet(() -> {
                    ManuscriptCoverDesign created = new ManuscriptCoverDesign();
                    created.setTransactionId(transactionId);
                    return created;
                });
        CoverPageDesign normalized = normalizeOrDefault(request.design());
        int fCount = normalized.frontCoverPageCount() != null
                ? Math.max(0, normalized.frontCoverPageCount())
                : (request.includeFrontCover() ? 1 : 0);
        int bCount = normalized.backCoverPageCount() != null
                ? Math.max(0, normalized.backCoverPageCount())
                : (request.includeBackCover() ? 1 : 0);
        entity.setTemplateId(request.templateId());
        entity.setIncludeFrontCover(fCount > 0);
        entity.setIncludeBackCover(bCount > 0);
        entity.setFrontCoverPageCount(fCount);
        entity.setBackCoverPageCount(bCount);
        entity.setDesignJson(writeJson(normalized));
        entity.setUpdatedBy(actor);
        entity.setUpdatedAt(OffsetDateTime.now());
        ManuscriptCoverDesign saved = manuscriptCoverRepository.save(entity);
        return new ManuscriptCoverResponse(
                saved.getTransactionId(),
                true,
                saved.getTemplateId(),
                saved.isIncludeFrontCover(),
                saved.isIncludeBackCover(),
                applyStoredCounts(saved, readJson(saved.getDesignJson())),
                saved.getUpdatedBy(),
                saved.getUpdatedAt()
        );
    }

    @Transactional
    public void deleteManuscriptCover(String transactionId) {
        manuscriptCoverRepository.deleteByTransactionId(transactionId);
    }

    @Transactional(readOnly = true)
    public ResolvedCoverPages resolveForExport(String transactionId) {
        return manuscriptCoverRepository.findByTransactionId(transactionId)
                .map(entity -> new ResolvedCoverPages(
                        entity.isIncludeFrontCover(),
                        entity.isIncludeBackCover(),
                        applyStoredCounts(entity, readJson(entity.getDesignJson()))
                ))
                .filter(ResolvedCoverPages::hasAny)
                .orElse(null);
    }

    private static CoverPageDesign applyStoredCounts(ManuscriptCoverDesign entity, CoverPageDesign design) {
        int f = entity.getFrontCoverPageCount() != null
                ? Math.max(0, entity.getFrontCoverPageCount())
                : (design.frontCoverPageCount() != null ? design.frontCoverPageCount() : (entity.isIncludeFrontCover() ? 1 : 0));
        int b = entity.getBackCoverPageCount() != null
                ? Math.max(0, entity.getBackCoverPageCount())
                : (design.backCoverPageCount() != null ? design.backCoverPageCount() : (entity.isIncludeBackCover() ? 1 : 0));
        return withCounts(design, f, b);
    }

    private static CoverPageDesign withCounts(CoverPageDesign d, int frontCount, int backCount) {
        CoverPageDesign base = (d == null ? CoverPageDesign.defaultBooklet(null, null, null) : d).normalized();
        return new CoverPageDesign(
                base.bilingual(), base.showQrCode(), base.paperCode(), base.bookletNumberLabel(), base.bookletNumber(),
                base.showWatermark(), base.examTitle(), base.courseTitle(), base.subjectSubtitle(), base.seriesLabel(),
                base.series(), base.availableSeries(), base.timeEn(), base.timeHi(), base.maxMarksEn(), base.maxMarksHi(),
                base.invigilatorLabelEn(), base.invigilatorLabelHi(), base.candidateHeadingEn(), base.candidateHeadingHi(),
                base.candidateFields(), base.frontInstructionsTitleEn(), base.frontInstructionsTitleHi(),
                base.frontInstructions(), base.frontFooterNoteEn(), base.frontFooterNoteHi(), base.frontCustomBlocks(),
                base.backShowQrCode(), base.backInstructionsTitleEn(), base.backInstructionsTitleHi(),
                base.backInstructionsBeforeExample(), base.showOmrExample(), base.omrExampleTitleEn(),
                base.omrExampleTitleHi(), base.omrExampleNoteEn(), base.omrExampleNoteHi(),
                base.backInstructionsAfterExample(), base.backCustomBlocks(), base.seriesOverrides(),
                frontCount, backCount, base.effectiveFrontPages(frontCount), base.effectiveBackPages(backCount)
        ).normalized();
    }

    private CatchVariables loadCatchVariables(String transactionId) {
        if (transactionId == null || transactionId.isBlank()) {
            return null;
        }
        ManuscriptProcessingTransaction tx = transactionRepository.findById(transactionId).orElse(null);
        if (tx == null) {
            return null;
        }
        ProgramMaster program = tx.getProgramId() != null
                ? programRepository.findById(tx.getProgramId()).orElse(null)
                : null;
        SubjectMaster subject = tx.getSubjectId() != null
                ? subjectRepository.findById(tx.getSubjectId()).orElse(null)
                : null;
        GroupMaster group = program != null && program.getGroupId() != null
                ? groupRepository.findById(program.getGroupId()).orElse(null)
                : null;
        ExamTypeMaster examType = program != null && program.getExamTypeId() != null
                ? examTypeRepository.findById(program.getExamTypeId()).orElse(null)
                : null;
        SessionMaster session = program != null && program.getSessionId() != null
                ? sessionRepository.findById(program.getSessionId()).orElse(null)
                : null;

        return new CatchVariables(
                tx.getTransactionId(),
                tx.getCode(),
                tx.getOriginalFileName(),
                group != null ? group.getGroupName() : "",
                program != null ? program.getProgramCode() : "",
                program != null ? program.getProgramName() : "",
                subject != null ? subject.getSubjectName() : "",
                examType != null ? examType.getExamTypeName() : "",
                session != null ? session.getSessionName() : "",
                examType != null ? examType.getDurationMinutes() : null,
                tx.getQuestionsFound() > 0 ? tx.getQuestionsFound() : null,
                tx.getLanguage()
        );
    }

    private CoverTemplateResponse toTemplateResponse(CoverPageTemplate entity) {
        return new CoverTemplateResponse(
                entity.getId(),
                entity.getName(),
                readJson(entity.getDesignJson()),
                entity.getCreatedBy(),
                entity.getUpdatedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private CoverPageDesign normalizeOrDefault(CoverPageDesign design) {
        return (design == null ? CoverPageDesign.defaultBooklet(null, null, null) : design).withSyncedLegacyFields();
    }

    private String writeJson(CoverPageDesign design) {
        return objectMapper.writeValueAsString(design);
    }

    private CoverPageDesign readJson(String json) {
        try {
            return objectMapper.readValue(json, CoverPageDesign.class).normalized();
        } catch (RuntimeException ex) {
            return CoverPageDesign.defaultBooklet(null, null, null);
        }
    }

    private static String unwrapParens(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.startsWith("(") && t.endsWith(")") && t.length() >= 2) {
            return t.substring(1, t.length() - 1).trim();
        }
        return t;
    }
}
