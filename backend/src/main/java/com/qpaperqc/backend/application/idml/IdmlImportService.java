package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.TransactionLogService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlImportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.IdmlImportQuestionPreview;
import com.qpaperqc.backend.web.dto.IdmlImportResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads back a human-corrected IDML: {@link #preview} parses and validates without persisting
 * anything; {@link #confirm} parses again (not "commit what preview computed" — a fresh parse, so
 * there's no server-side staging to drift out of sync) and persists an {@link IdmlImportBatch}.
 */
@Service
public class IdmlImportService {

    private final MasterContentBatchRepository masterContentBatchRepository;
    private final IdmlImportBatchRepository idmlImportBatchRepository;
    private final ManuscriptProcessingTransactionRepository manuscriptProcessingTransactionRepository;
    private final IdmlPackageReader reader;
    private final IdmlSignatureService signatureService;
    private final FileStorageService fileStorageService;
    private final TransactionLogService transactionLogService;

    public IdmlImportService(MasterContentBatchRepository masterContentBatchRepository,
                              IdmlImportBatchRepository idmlImportBatchRepository,
                              ManuscriptProcessingTransactionRepository manuscriptProcessingTransactionRepository,
                              IdmlPackageReader reader,
                              IdmlSignatureService signatureService,
                              FileStorageService fileStorageService,
                              TransactionLogService transactionLogService) {
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.idmlImportBatchRepository = idmlImportBatchRepository;
        this.manuscriptProcessingTransactionRepository = manuscriptProcessingTransactionRepository;
        this.reader = reader;
        this.signatureService = signatureService;
        this.fileStorageService = fileStorageService;
        this.transactionLogService = transactionLogService;
    }

    // Read-only transaction: the checks read the Master Content batch's questions, which load lazily.
    @Transactional(readOnly = true)
    public IdmlImportResponse preview(String transactionId, MultipartFile file, List<MultipartFile> linkedImages,
                                       int frontCoverPageCount, int backCoverPageCount) {
        requireValidFile(file);
        IdmlPackageReader.ParsedPackage parsed = parse(file);
        validateProvenance(transactionId, parsed);
        requireVisualQc(parsed);
        validateQuestionNumbers(transactionId, parsed);
        int roughWorkPages = validatePages(parsed, frontCoverPageCount, backCoverPageCount);
        List<IdmlPackageReader.ParsedQuestion> resolved = resolveLinkedImages(parsed.questions(), linkedImages);
        return toResponse(parsed, resolved, roughWorkPages);
    }

    @Transactional
    public IdmlImportResponse confirm(String transactionId, MultipartFile file, List<MultipartFile> linkedImages,
                                       int frontCoverPageCount, int backCoverPageCount, String actorUsername) {
        requireValidFile(file);
        IdmlPackageReader.ParsedPackage parsed = parse(file);
        validateProvenance(transactionId, parsed);
        requireVisualQc(parsed);
        validateQuestionNumbers(transactionId, parsed);
        int roughWorkPages = validatePages(parsed, frontCoverPageCount, backCoverPageCount);
        List<IdmlPackageReader.ParsedQuestion> resolved = resolveLinkedImages(parsed.questions(), linkedImages);

        String tenantSubDir = "idml-imports/" + TenantContext.get() + "/" + transactionId;
        FileStorageService.StoredFile stored = fileStorageService.store(file, tenantSubDir);

        IdmlImportBatch batchEntity = new IdmlImportBatch();
        batchEntity.setTransactionId(transactionId);
        batchEntity.setActualPageCount(parsed.actualPageCount());
        batchEntity.setFrontCoverPageCount(frontCoverPageCount);
        batchEntity.setBackCoverPageCount(backCoverPageCount);
        batchEntity.setStoragePath(stored.relativePath());
        batchEntity.setImportedBy(actorUsername);
        batchEntity.setContentPageHeights(parsed.contentPages().stream()
                .map(p -> String.valueOf(Math.round(p.filledHeight() * 100) / 100.0))
                .collect(java.util.stream.Collectors.joining(",")));
        // question → its {content page, position}s in page order; a number printed twice (a paper with
        // each language as its own entry) has one place per copy, handed out in order.
        Map<String, java.util.ArrayDeque<int[]>> placesByQuestion = new LinkedHashMap<>();
        for (int page = 0; page < parsed.contentPages().size(); page++) {
            List<String> numbers = parsed.contentPages().get(page).questionNumbers();
            for (int position = 0; position < numbers.size(); position++) {
                placesByQuestion.computeIfAbsent(numbers.get(position), k -> new java.util.ArrayDeque<>())
                        .add(new int[] {page + 1, position + 1});
            }
        }

        for (IdmlPackageReader.ParsedQuestion parsedQuestion : resolved) {
            IdmlImportQuestion question = new IdmlImportQuestion();
            question.setQuestionNumber(parsedQuestion.questionNumber());
            question.setRenderedHeightPoints(parsedQuestion.renderedHeightPoints());
            question.setHasRealImage(parsedQuestion.hasRealImage());
            java.util.ArrayDeque<int[]> places = placesByQuestion.get(parsedQuestion.questionNumber());
            int[] place = places == null ? null : places.poll();
            if (place != null) {
                question.setPageNumber(place[0]);
                question.setPositionOnPage(place[1]);
            }
            if (parsedQuestion.embeddedImageBytes() != null) {
                String extension = parsedQuestion.embeddedImageExtension() != null
                        ? parsedQuestion.embeddedImageExtension() : ".bin";
                FileStorageService.StoredFile storedImage = fileStorageService.storeBytes(
                        parsedQuestion.embeddedImageBytes(), tenantSubDir + "/images", extension);
                question.setImagePath(storedImage.relativePath());
            }
            batchEntity.addQuestion(question);
        }

        IdmlImportBatch saved = idmlImportBatchRepository.saveAndFlush(batchEntity);
        transactionLogService.record("IdmlImport", saved.getId(), "ADD", null, snapshot(saved), actorUsername);

        return toResponse(parsed, resolved, roughWorkPages);
    }

    /** Matches each "placed but not embedded" question's linkedFilename against a separately
     * uploaded linked-image file's original filename (case-insensitive, basename only — matching
     * what InDesign's own LinkResourceURI and a browser file picker both naturally produce). A
     * question whose image was already embedded, or has no match among the uploads, passes through
     * unchanged — the preview response surfaces the difference via imagePlacedButNotEmbedded. */
    private List<IdmlPackageReader.ParsedQuestion> resolveLinkedImages(List<IdmlPackageReader.ParsedQuestion> questions,
                                                                        List<MultipartFile> linkedImages) {
        if (linkedImages == null || linkedImages.isEmpty()) {
            return questions;
        }
        Map<String, MultipartFile> byFilename = new LinkedHashMap<>();
        for (MultipartFile image : linkedImages) {
            String name = image.getOriginalFilename();
            if (name != null) {
                byFilename.put(name.toLowerCase(Locale.ROOT), image);
            }
        }

        return questions.stream()
                .map(q -> {
                    if (!q.imagePlacedButNotEmbedded() || q.linkedFilename() == null) {
                        return q;
                    }
                    MultipartFile match = byFilename.get(q.linkedFilename().toLowerCase(Locale.ROOT));
                    if (match == null) {
                        return q;
                    }
                    try {
                        String extension = extensionOf(match.getOriginalFilename());
                        return q.withResolvedImage(match.getBytes(), extension);
                    } catch (IOException e) {
                        throw new UncheckedIOException("Failed to read linked image: " + match.getOriginalFilename(), e);
                    }
                })
                .toList();
    }

    private static String extensionOf(String filename) {
        if (filename == null) {
            return ".bin";
        }
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot) : ".bin";
    }

    /** Two checks, in the order the business asked for: (1) the manuscript this file was generated
     * for must be the one the user clicked "Import" on — both by transactionId (the signature's own
     * scope) and by the human-readable manuscript name, since a name mismatch is the more legible
     * error for "you picked the wrong file"; (2) the HMAC signature must verify, proving the file's
     * provenance fields haven't been altered since {@link IdmlTemplateGenerator} wrote them. */
    private void validateProvenance(String transactionId, IdmlPackageReader.ParsedPackage parsed) {
        IdmlPackageReader.ProvenanceMeta provenance = parsed.provenance();
        if (provenance == null || provenance.signature() == null) {
            throw new IllegalArgumentException(
                    "This file has no QPaperQC provenance information — it wasn't generated by this "
                            + "system's Export to IDML feature, so it can't be imported");
        }

        ManuscriptProcessingTransaction transaction = manuscriptProcessingTransactionRepository
                .findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No manuscript transaction found: " + transactionId));
        String expectedName = transaction.getOriginalFileName();

        if (!Objects.equals(provenance.manuscriptId(), transactionId)
                || !Objects.equals(provenance.manuscriptName(), expectedName)) {
            throw new IllegalArgumentException(
                    "This file was generated for a different manuscript (\"" + provenance.manuscriptName()
                            + "\") — you may have picked the wrong file. Expected: \"" + expectedName + "\"");
        }

        boolean signatureValid = signatureService.verify(provenance.manuscriptId(), provenance.manuscriptName(),
                provenance.generatedAt(), provenance.signature());
        if (!signatureValid) {
            throw new IllegalStateException(
                    "This file's provenance signature does not match its contents — it may have been "
                            + "altered since it was exported, or did not genuinely come from this system");
        }
    }

    private MasterContentBatch validateQuestionNumbers(String transactionId, IdmlPackageReader.ParsedPackage parsed) {
        MasterContentBatch batch = masterContentBatchRepository
                .findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException(
                        "No Master Content has been transferred yet for " + transactionId));

        Set<String> expected = batch.getQuestions().stream()
                .map(MasterContentQuestion::getQuestionNumber)
                .collect(Collectors.toSet());
        Set<String> actual = parsed.questions().stream()
                .map(IdmlPackageReader.ParsedQuestion::questionNumber)
                .collect(Collectors.toSet());

        if (!expected.equals(actual)) {
            throw new IllegalArgumentException(
                    "Uploaded file's questions (" + actual.size() + ") do not match this manuscript's "
                            + "transferred questions (" + expected.size() + ") — wrong file, or questions were added/removed/renumbered?");
        }
        return batch;
    }

    static final String NOT_QCED_MESSAGE = "This file has not been QCed — it is the IDML exactly as QPaperQC exported "
            + "it. Open it in InDesign, complete the visual QC, then use File → Export → InDesign Markup (IDML) and "
            + "import that file.";

    /** Only a file that went through InDesign carries the real, laid-out heights jumbling relies on —
     * and only then can it have been visually QCed. Opening alone doesn't change the .idml file; it
     * must be exported again from InDesign. And a question's text and options must never be split
     * across pages. */
    private void requireVisualQc(IdmlPackageReader.ParsedPackage parsed) {
        if (!parsed.exportedFromInDesign()) {
            throw new IllegalArgumentException(NOT_QCED_MESSAGE);
        }
        if (!parsed.splitQuestions().isEmpty()) {
            String which = parsed.splitQuestions().stream().map(q -> "Q" + q).collect(java.util.stream.Collectors.joining(", "));
            throw new IllegalArgumentException(which + (parsed.splitQuestions().size() == 1 ? " is" : " are")
                    + " split across pages — a question's text and all its options must be on one page. Move "
                    + (parsed.splitQuestions().size() == 1 ? "it" : "them")
                    + " onto a single page in InDesign, export the IDML again and import that file.");
        }
    }

    /**
     * The file's pages as the reviewer left them: the pages holding questions must follow each other
     * (no empty page among them) and start right after the front covers the user entered; what's
     * left after them, less the back covers, is rough work. Returns the rough-work page count. The
     * number of questions on each page is whatever the reviewer arrived at — jumbling follows it.
     */
    private int validatePages(IdmlPackageReader.ParsedPackage parsed, int frontCoverPageCount, int backCoverPageCount) {
        if (frontCoverPageCount < 0 || backCoverPageCount < 0) {
            throw new IllegalArgumentException("Cover page counts cannot be negative");
        }
        List<IdmlPackageReader.ContentPage> pages = parsed.contentPages();
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("No pages with questions were found in this file");
        }
        int first = pages.get(0).pageIndex();
        for (int i = 1; i < pages.size(); i++) {
            if (pages.get(i).pageIndex() != first + i) {
                throw new IllegalArgumentException("Page " + (first + i + 1) + " has no questions but lies between pages "
                        + "that do — remove the empty page (or move questions onto it) in InDesign and export again.");
            }
        }
        if (first != frontCoverPageCount) {
            throw new IllegalArgumentException("The questions start on page " + (first + 1) + ", so this file has "
                    + first + " front cover page" + (first == 1 ? "" : "s") + ", not " + frontCoverPageCount
                    + " — check the front cover count you entered.");
        }
        int roughWorkPages = parsed.actualPageCount() - frontCoverPageCount - pages.size() - backCoverPageCount;
        if (roughWorkPages < 0) {
            throw new IllegalArgumentException(String.format(
                    "Page count mismatch: %d front cover + %d content + %d back cover = %d, but the file has %d pages "
                            + "— check the back cover count you entered.",
                    frontCoverPageCount, pages.size(), backCoverPageCount,
                    frontCoverPageCount + pages.size() + backCoverPageCount, parsed.actualPageCount()));
        }
        return roughWorkPages;
    }

    private IdmlPackageReader.ParsedPackage parse(MultipartFile file) {
        try {
            return reader.parse(file.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read uploaded file", e);
        }
    }

    private void requireValidFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("An IDML file is required");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".idml")) {
            throw new IllegalArgumentException("File must be a .idml file");
        }
    }

    private IdmlImportResponse toResponse(IdmlPackageReader.ParsedPackage parsed,
                                          List<IdmlPackageReader.ParsedQuestion> questions, int roughWorkPages) {
        List<IdmlImportQuestionPreview> previews = questions.stream()
                .map(q -> new IdmlImportQuestionPreview(
                        q.questionNumber(), q.renderedHeightPoints(), q.hasRealImage(), q.imagePlacedButNotEmbedded()))
                .toList();
        return new IdmlImportResponse(parsed.actualPageCount(), previews,
                parsed.contentPages().stream().map(p -> p.questionNumbers().size()).toList(), roughWorkPages);
    }

    private Map<String, Object> snapshot(IdmlImportBatch batch) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("transactionId", batch.getTransactionId());
        map.put("actualPageCount", batch.getActualPageCount());
        map.put("storagePath", batch.getStoragePath());
        map.put("questionCount", batch.getQuestions().size());
        return map;
    }
}
