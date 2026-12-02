package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.application.ai.AiUsageContext;
import static com.qpaperqc.backend.application.ManuscriptProcessingService.STATUS_FAILED;
import static com.qpaperqc.backend.application.ManuscriptProcessingService.STATUS_PROCESSED;
import static com.qpaperqc.backend.application.ManuscriptProcessingService.STATUS_UNDER_PROCESSING;

import com.qpaperqc.backend.infrastructure.config.GeminiProperties;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractionRecordRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Orchestrates the end-to-end extraction flow (question-extractor.md §2) as a background job:
 * chunk the PDF, extract each chunk (with bounded concurrency and recursive resplit-on-truncation,
 * §4/§7), concatenate in order, persist, and reflect the outcome on the manuscript transaction's
 * status. Runs on the shared {@code taskExecutor} pool — see AsyncConfig.
 */
@Service
public class QuestionExtractionService {

    private static final Logger log = LoggerFactory.getLogger(QuestionExtractionService.class);
    private static final int MAX_RESPLIT_DEPTH = 4;
    /** Extra attempts for a batch that broke the NO TRANSLATION rule — see {@link #extractEnforcingNoTranslation}. */
    private static final int MAX_TRANSLATION_RETRIES = 2;
    /** Rounds of re-running batches with missing questions — see {@link #rerunBatchesWithMissingQuestions}. */
    private static final int MAX_MISSING_RERUN_ROUNDS = 2;

    /** Makes each Gemini call's group refs unique — see {@link #toPart}. */
    private final AtomicInteger callSequence = new AtomicInteger();

    private final PdfSplitterService pdfSplitterService;
    private final GeminiExtractionClient geminiExtractionClient;
    private final GeminiProperties geminiProperties;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final ExtractionRecordRepository extractionRecordRepository;
    private final FileStorageService fileStorageService;

    public QuestionExtractionService(PdfSplitterService pdfSplitterService,
                                      GeminiExtractionClient geminiExtractionClient,
                                      GeminiProperties geminiProperties,
                                      ManuscriptProcessingTransactionRepository transactionRepository,
                                      ExtractionRecordRepository extractionRecordRepository,
                                      FileStorageService fileStorageService) {
        this.pdfSplitterService = pdfSplitterService;
        this.geminiExtractionClient = geminiExtractionClient;
        this.geminiProperties = geminiProperties;
        this.transactionRepository = transactionRepository;
        this.extractionRecordRepository = extractionRecordRepository;
        this.fileStorageService = fileStorageService;
    }

    /**
     * Fire-and-forget entry point. {@code tenantId} must be captured on the caller's request
     * thread (via {@link TenantContext#get()}) and passed in explicitly — this method runs on a
     * pooled background thread where the request's TenantContext ThreadLocal is not present, and
     * every repository call here goes through the tenant-routing datasource that depends on it.
     */
    @Async("taskExecutor")
    public void extractAsync(String transactionId, UUID tenantId) {
        TenantContext.set(tenantId);
        MDC.put(AiUsageContext.MDC_TRANSACTION, transactionId);
        try {
            runExtraction(transactionId, tenantId);
        } finally {
            MDC.remove(AiUsageContext.MDC_TRANSACTION);
            TenantContext.clear();
        }
    }

    /**
     * Fetches the latest extraction record for a transaction with its questions/options/
     * optionLabels fully initialized, so callers (controllers) can read them after this method
     * returns even though {@code spring.jpa.open-in-view} is disabled and the Hibernate session
     * closes at the end of this transactional boundary. Returns null if no extraction record
     * exists yet.
     */
    @Transactional(readOnly = true)
    public ExtractionRecord getLatestExtractionRecord(String transactionId) {
        List<ExtractionRecord> records = extractionRecordRepository.findByTransactionIdOrderByCreatedAtDesc(transactionId);
        if (records.isEmpty()) {
            return null;
        }

        ExtractionRecord record = records.get(0);
        for (ExtractedQuestion question : record.getQuestions()) {
            question.getOptions().size(); // force-initialize the nested lazy collection
            question.getOptionLabels().size(); // same — separate table, needs its own force-initialize
        }
        record.getGroups().size(); // passage / shared-figure groups — same reason
        return record;
    }

    private void runExtraction(String transactionId, UUID tenantId) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId).orElse(null);
        if (transaction == null) {
            log.error("Extraction job started for unknown transaction {}", transactionId);
            return;
        }

        // Redundant with startProcessing() (which already flips this synchronously before
        // triggering this async job) but harmless — also defensively clears any stale
        // failureReason from a previous attempt.
        markStatus(transactionId, STATUS_UNDER_PROCESSING, null);

        byte[] pdfBytes;
        List<QuestionRow> rows;
        List<QuestionGroupRow> groups;
        List<String> extractionNotes = new ArrayList<>();
        try {
            pdfBytes = fileStorageService.read(transaction.getFilePath());
            PaperLanguage paperLanguage = PaperLanguage.fromValueOrDefault(transaction.getLanguage());
            QuestionGroupStitcher.Part extracted =
                    extractAllChunks(transactionId, tenantId, pdfBytes, paperLanguage, new ExtractionOptions(transaction.isImageCaptureEnabled(), transaction.isSectionedPaper()), extractionNotes);
            rows = extracted.rows();
            groups = extracted.groups();
        } catch (GeminiExtractionException e) {
            log.warn("Extraction failed for transaction {}: {}", transactionId, e.getMessage());
            markStatus(transactionId, STATUS_FAILED, e.getMessage());
            return;
        } catch (Exception e) {
            log.error("Unexpected error extracting transaction {}", transactionId, e);
            markStatus(transactionId, STATUS_FAILED, "Unexpected error during extraction: " + e.getMessage());
            return;
        }

        if (rows.isEmpty()) {
            markStatus(transactionId, STATUS_FAILED, "No questions could be extracted from this PDF.");
            return;
        }

        PaperLanguage paperLanguage = PaperLanguage.fromValueOrDefault(transaction.getLanguage());
        ExtractionRecord saved = persist(transaction, pdfBytes, paperLanguage, rows, groups, extractionNotes);
        if (saved == null) {
            markStatus(transactionId, STATUS_FAILED,
                    "Extraction succeeded (" + rows.size() + " questions) but saving to the database failed.");
        } else {
            markStatus(transactionId, STATUS_PROCESSED, null);
        }
    }

    private QuestionGroupStitcher.Part extractAllChunks(String transactionId, UUID tenantId, byte[] pdfBytes,
                                                         PaperLanguage paperLanguage, ExtractionOptions options,
                                                         List<String> extractionNotes) {
        List<PdfSplitterService.PdfChunk> chunks =
                pdfSplitterService.splitByPageCount(pdfBytes, geminiProperties.extractionPagesPerChunk());
        int totalPages = chunks.stream().mapToInt(PdfSplitterService.PdfChunk::pageCount).sum();
        initializeChunkProgress(transactionId, chunks.size(), totalPages);
        PageProgressTracker pageProgress = new PageProgressTracker(transactionId, tenantId, chunks);

        ExecutorService chunkExecutor = Executors.newFixedThreadPool(
                Math.max(1, geminiProperties.extractionConcurrency()));
        try {
            List<CompletableFuture<QuestionGroupStitcher.Part>> futures = new ArrayList<>(chunks.size());
            for (int i = 0; i < chunks.size(); i++) {
                PdfSplitterService.PdfChunk chunk = chunks.get(i);
                int chunkIndex = i;
                AbsolutePageProgress progress = (absolutePage, questionsSoFar) ->
                        pageProgress.onStreamProgress(chunkIndex, absolutePage, questionsSoFar);
                CompletableFuture<QuestionGroupStitcher.Part> future = CompletableFuture
                        .supplyAsync(() -> extractChunkResplitting(chunk.bytes(), paperLanguage, 0, chunk.startPage(),
                                options, progress), AiUsageContext.propagating(chunkExecutor))
                        .whenComplete((result, ex) -> {
                            if (result != null) {
                                pageProgress.onChunkComplete(chunkIndex, result.rows().size());
                            }
                            recordChunkProgress(transactionId, tenantId);
                        });
                futures.add(future);
            }

            // Order-preserving: iterate futures in chunk order, not first-finished-first-appended —
            // the stitcher relies on that order to join a passage to questions in the next chunk.
            List<QuestionGroupStitcher.Part> parts = new ArrayList<>();
            for (CompletableFuture<QuestionGroupStitcher.Part> future : futures) {
                parts.add(joinUnwrapped(future));
            }
            return rerunBatchesWithMissingQuestions(transactionId, chunks, parts, paperLanguage, options,
                    chunkExecutor, extractionNotes);
        } finally {
            chunkExecutor.shutdown();
        }
    }

    /**
     * Automatic re-run for missing questions. The model doesn't answer identically every time, and
     * now and then skips a run of questions in a batch (on a real paper: English Q31–46 and Hindi
     * Q58–60 in one batch, all present on a re-run). After all batches are read, the completeness
     * checks locate any missing questions by page; only the batches covering those pages are sent
     * again (each re-run goes through the same NO TRANSLATION guard), and a re-run is kept only if
     * the paper then has fewer missing questions and no more translated-looking pages. Up to
     * {@link #MAX_MISSING_RERUN_ROUNDS} rounds; anything still missing is flagged for review. A kept
     * re-run is noted in {@code extractionNotes}, so the review notes say which pages were read twice.
     */
    private QuestionGroupStitcher.Part rerunBatchesWithMissingQuestions(String transactionId,
                                                                       List<PdfSplitterService.PdfChunk> chunks,
                                                                       List<QuestionGroupStitcher.Part> parts,
                                                                       PaperLanguage paperLanguage,
                                                                       ExtractionOptions options,
                                                                       ExecutorService chunkExecutor,
                                                                       List<String> extractionNotes) {
        boolean bilingual = paperLanguage == PaperLanguage.BILINGUAL;
        QuestionGroupStitcher.Part current = QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(parts));
        Quality currentQuality = quality(current, bilingual);

        for (int round = 1; round <= MAX_MISSING_RERUN_ROUNDS && currentQuality.missing() > 0; round++) {
            List<Integer> toRerun = new ArrayList<>();
            for (int i = 0; i < chunks.size(); i++) {
                PdfSplitterService.PdfChunk chunk = chunks.get(i);
                int first = chunk.startPage();
                int last = chunk.startPage() + chunk.pageCount() - 1;
                boolean covers = currentQuality.missingAt().stream()
                        .anyMatch(m -> m.pageFrom() <= last && m.pageTo() >= first);
                if (covers) {
                    toRerun.add(i);
                }
            }
            if (toRerun.isEmpty()) {
                break;
            }
            log.info("Transaction {}: {} question(s) look missing — re-running batch(es) {} (round {} of {})",
                    transactionId, currentQuality.missing(), toRerun, round, MAX_MISSING_RERUN_ROUNDS);

            List<CompletableFuture<QuestionGroupStitcher.Part>> reruns = new ArrayList<>();
            for (int i : toRerun) {
                PdfSplitterService.PdfChunk chunk = chunks.get(i);
                reruns.add(CompletableFuture.supplyAsync(() -> extractChunkResplitting(chunk.bytes(), paperLanguage, 0,
                        chunk.startPage(), options, (page, questions) -> { }), AiUsageContext.propagating(chunkExecutor)));
            }
            List<QuestionGroupStitcher.Part> candidate = new ArrayList<>(parts);
            for (int k = 0; k < toRerun.size(); k++) {
                try {
                    candidate.set(toRerun.get(k), joinUnwrapped(reruns.get(k)));
                } catch (RuntimeException e) {
                    log.warn("Re-run of batch {} failed — keeping its first result: {}", toRerun.get(k), e.getMessage());
                }
            }
            QuestionGroupStitcher.Part candidateResult = QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(candidate));
            Quality candidateQuality = quality(candidateResult, bilingual);
            if (candidateQuality.missing() < currentQuality.missing()
                    && candidateQuality.translatedPages() <= currentQuality.translatedPages()) {
                log.info("Transaction {}: re-run reduced missing questions from {} to {}", transactionId,
                        currentQuality.missing(), candidateQuality.missing());
                extractionNotes.add("Pages " + pageRanges(chunks, toRerun) + " were read a second time because "
                        + currentQuality.missing() + " question(s) looked missing; the second reading was kept ("
                        + candidateQuality.missing() + " still missing) — check those pages against the scan.");
                parts = candidate;
                current = candidateResult;
                currentQuality = candidateQuality;
            } else {
                log.info("Transaction {}: re-run did not improve the result ({} missing) — kept the earlier one",
                        transactionId, candidateQuality.missing());
            }
        }
        return current;
    }

    private static String pageRanges(List<PdfSplitterService.PdfChunk> chunks, List<Integer> indexes) {
        List<String> ranges = new ArrayList<>();
        for (int i : indexes) {
            int first = chunks.get(i).startPage();
            int last = first + chunks.get(i).pageCount() - 1;
            ranges.add(first == last ? String.valueOf(first) : first + "–" + last);
        }
        return String.join(", ", ranges);
    }

    private record Quality(int missing, int translatedPages, List<ExtractionConsistencyCheck.MissingQuestions> missingAt) {
    }

    /** Measured on the script-corrected labels, exactly as the result would be saved. */
    private Quality quality(QuestionGroupStitcher.Part result, boolean bilingual) {
        List<QuestionRow> rows = bilingual ? ScriptLanguageCheck.apply(result.rows()).rows() : result.rows();
        List<ExtractionConsistencyCheck.MissingQuestions> missing = ExtractionConsistencyCheck.findMissing(rows, bilingual);
        return new Quality(ExtractionConsistencyCheck.countMissing(missing),
                ScriptLanguageCheck.mixedScriptPages(rows).size(), missing);
    }

    private void initializeChunkProgress(String transactionId, int totalChunks, int totalPages) {
        transactionRepository.findById(transactionId).ifPresent(transaction -> {
            transaction.setTotalChunks(totalChunks);
            transaction.setCompletedChunks(0);
            transaction.setTotalPages(totalPages);
            transaction.setPagesProcessed(0);
            transaction.setQuestionsFound(0);
            transactionRepository.save(transaction);
        });
    }

    /**
     * Runs on a {@code chunkExecutor} pool thread, not the {@code @Async} thread that
     * {@link TenantContext#set(UUID)} was called on — that ThreadLocal doesn't carry over, so it
     * must be set again here for the tenant-routing datasource to resolve this update correctly.
     */
    private void recordChunkProgress(String transactionId, UUID tenantId) {
        runInTenant(tenantId, () -> {
            try {
                transactionRepository.incrementCompletedChunks(transactionId);
            } catch (Exception e) {
                log.warn("Failed to record chunk progress for transaction {}", transactionId, e);
            }
        });
    }

    /**
     * Restores whatever tenant was already set rather than blindly clearing — a
     * {@code whenComplete} callback runs on the {@code @Async} extraction thread itself if the
     * future had already completed when it was attached, and clearing there would strip the
     * tenant from the rest of {@link #runExtraction} (persist, markStatus).
     */
    private void runInTenant(UUID tenantId, Runnable action) {
        UUID previous = TenantContext.get();
        TenantContext.set(tenantId);
        try {
            action.run();
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    /** Progress callback in manuscript-absolute page numbers (0 = no page seen yet). */
    @FunctionalInterface
    private interface AbsolutePageProgress {
        void report(int absolutePage, int questionsSoFar);
    }

    /**
     * Aggregates live per-chunk progress (chunks stream concurrently) into the transaction's
     * pages_processed / questions_found columns that the Digital Typing screen polls.
     *
     * <p>A question reported on page p means every page before p in that chunk is finished —
     * p itself may still have more questions coming, so it only counts once the next page shows
     * up or the chunk completes. Per-chunk values only ever go up (a retried or resplit Gemini
     * call restarts its own counts from zero), except that a completed chunk's question count is
     * replaced by its exact row count. Writes are skipped when nothing changed and throttled when
     * only the question count moved, since that ticks on almost every streamed fragment.
     */
    private final class PageProgressTracker {
        private static final long QUESTION_ONLY_WRITE_INTERVAL_MS = 1000;

        private final String transactionId;
        private final UUID tenantId;
        private final List<PdfSplitterService.PdfChunk> chunks;
        private final int[] pagesDone;
        private final int[] questionsFound;
        private int lastWrittenPages = 0;
        private int lastWrittenQuestions = 0;
        private long lastWriteAtMs = 0;

        PageProgressTracker(String transactionId, UUID tenantId, List<PdfSplitterService.PdfChunk> chunks) {
            this.transactionId = transactionId;
            this.tenantId = tenantId;
            this.chunks = chunks;
            this.pagesDone = new int[chunks.size()];
            this.questionsFound = new int[chunks.size()];
        }

        synchronized void onStreamProgress(int chunkIndex, int absolutePage, int questionsSoFar) {
            PdfSplitterService.PdfChunk chunk = chunks.get(chunkIndex);
            if (absolutePage > 0) {
                int finishedInChunk = Math.min(chunk.pageCount(), Math.max(0, absolutePage - chunk.startPage()));
                pagesDone[chunkIndex] = Math.max(pagesDone[chunkIndex], finishedInChunk);
            }
            questionsFound[chunkIndex] = Math.max(questionsFound[chunkIndex], questionsSoFar);
            flush(false);
        }

        synchronized void onChunkComplete(int chunkIndex, int rowCount) {
            pagesDone[chunkIndex] = chunks.get(chunkIndex).pageCount();
            questionsFound[chunkIndex] = rowCount;
            flush(true);
        }

        private void flush(boolean force) {
            int pages = Arrays.stream(pagesDone).sum();
            int questions = Arrays.stream(questionsFound).sum();
            if (pages == lastWrittenPages && questions == lastWrittenQuestions) {
                return;
            }
            long now = System.currentTimeMillis();
            if (!force && pages == lastWrittenPages && now - lastWriteAtMs < QUESTION_ONLY_WRITE_INTERVAL_MS) {
                return;
            }
            lastWrittenPages = pages;
            lastWrittenQuestions = questions;
            lastWriteAtMs = now;
            runInTenant(tenantId, () -> {
                try {
                    transactionRepository.updatePageProgress(transactionId, pages, questions);
                } catch (Exception e) {
                    log.warn("Failed to record page progress for transaction {}", transactionId, e);
                }
            });
        }
    }

    /**
     * {@code CompletableFuture.join()} wraps any exception thrown by the supplier in a
     * {@link java.util.concurrent.CompletionException} — unwrap back to the original cause (e.g.
     * {@link GeminiExtractionException}) so callers see a clean failure reason instead of a
     * doubly-wrapped exception-in-an-exception message.
     */
    private QuestionGroupStitcher.Part joinUnwrapped(CompletableFuture<QuestionGroupStitcher.Part> future) {
        try {
            return future.join();
        } catch (java.util.concurrent.CompletionException e) {
            Throwable cause = e.getCause();
            switch (cause) {
                case RuntimeException re -> throw re;
                case null -> throw e;
                default -> throw new GeminiExtractionException(cause.getMessage(), cause);
            }
        }
    }

    /**
     * {@code startPage} is the absolute manuscript page (1-indexed) that {@code pdfBytes}' own
     * first page corresponds to — Gemini only ever sees these bytes, so any page number it
     * reports is relative to them; every return path here converts back to an absolute page
     * number via {@link #withAbsolutePages} before handing rows back up the call stack, so a
     * caller above this method never has to know chunking happened at all.
     */
    private QuestionGroupStitcher.Part extractChunkResplitting(byte[] pdfBytes, PaperLanguage paperLanguage, int depth,
                                                                int startPage, ExtractionOptions options,
                                                                AbsolutePageProgress progress) {
        GeminiChunkResult result = extractEnforcingNoTranslation(pdfBytes, paperLanguage, options,
                startPage, progress);
        if (!result.truncated()) {
            return toPart(result, startPage);
        }

        int pageCount = pdfSplitterService.countPages(pdfBytes);
        if (pageCount <= 1 || depth >= MAX_RESPLIT_DEPTH) {
            log.warn("Chunk still truncated at depth {} ({} page(s)) — accepting {} recovered row(s); "
                    + "some questions may be missing.", depth, pageCount, result.rows().size());
            return toPart(result, startPage);
        }

        List<PdfSplitterService.PdfChunk> halves = pdfSplitterService.splitInHalf(pdfBytes, startPage);
        List<QuestionGroupStitcher.Part> parts = new ArrayList<>();
        for (PdfSplitterService.PdfChunk half : halves) {
            parts.add(extractChunkResplitting(half.bytes(), paperLanguage, depth + 1, half.startPage(),
                    options, progress));
        }
        return QuestionGroupStitcher.stitch(parts);
    }

    /**
     * NO TRANSLATION enforcement: if a batch comes back with a page whose single-language questions
     * are in different scripts — i.e. something was translated instead of typed as printed — the
     * batch is sent again (up to {@link #MAX_TRANSLATION_RETRIES} more times; the model does not
     * answer identically every time) and the cleanest answer is kept: fewest offending pages, then
     * most questions. Anything still left is flagged for review by {@link ScriptLanguageCheck}.
     */
    private GeminiChunkResult extractEnforcingNoTranslation(byte[] pdfBytes, PaperLanguage paperLanguage,
                                                            ExtractionOptions options, int startPage,
                                                            AbsolutePageProgress progress) {
        GeminiChunkResult best = null;
        int bestOffending = Integer.MAX_VALUE;
        for (int attempt = 0; attempt <= MAX_TRANSLATION_RETRIES; attempt++) {
            GeminiChunkResult result = geminiExtractionClient.extractChunk(pdfBytes, paperLanguage, options,
                    (relativePage, questionsSoFar) -> progress.report(
                            relativePage > 0 ? startPage + relativePage - 1 : 0, questionsSoFar));
            int offending = ScriptLanguageCheck.mixedScriptPages(result.rows()).size();
            if (best == null || offending < bestOffending
                    || (offending == bestOffending && result.rows().size() > best.rows().size())) {
                best = result;
                bestOffending = offending;
            }
            if (offending == 0) {
                break;
            }
            log.warn("Extraction batch starting at page {} returned translated-looking text on {} page(s) — attempt {} of {}",
                    startPage, offending, attempt + 1, MAX_TRANSLATION_RETRIES + 1);
        }
        return best;
    }

    /** Converts one call's rows and groups to absolute page numbers, and makes its group refs
     * unique across calls — Gemini restarts its own numbering (G1, G2, …) on every call.
     * {@link QuestionGroupStitcher#CONTINUED} is left as-is for the stitcher to resolve. */
    private QuestionGroupStitcher.Part toPart(GeminiChunkResult result, int startPage) {
        String prefix = "c" + callSequence.incrementAndGet() + ":";
        List<QuestionRow> rows = new ArrayList<>();
        for (QuestionRow row : withAbsolutePages(result.rows(), startPage)) {
            String ref = row.groupRef();
            rows.add(ref == null || QuestionGroupStitcher.CONTINUED.equals(ref) ? row : row.withGroupRef(prefix + ref));
        }
        List<QuestionGroupRow> groups = result.groups().stream()
                .map(g -> g.withRef(prefix + g.groupRef()).withAbsolutePage(startPage))
                .toList();
        return new QuestionGroupStitcher.Part(rows, groups);
    }

    /** Converts each row's chunk-relative page (as Gemini reported it, 1-indexed within the bytes
     * it was given) into the manuscript's absolute page number. Leaves {@code null} as-is —
     * Gemini not being sure which page is not something to guess around. {@code hasImage}/
     * {@code imageBox} pass through unchanged — see {@link QuestionRow}'s javadoc on why they
     * need no such conversion. */
    private List<QuestionRow> withAbsolutePages(List<QuestionRow> rows, int startPage) {
        return rows.stream()
                .map(row -> row.pageNumber() == null ? row : new QuestionRow(
                        row.questionNumber(), row.language(), row.question(), row.options(), row.optionLabels(),
                        row.correctAnswer(), startPage + row.pageNumber() - 1, row.hasImage(), row.imageBox(),
                        row.groupRef(), row.layout(), row.column()))
                .toList();
    }

    /**
     * Best-effort — a DB failure here is logged and returns null, never thrown (spec §8.1). No
     * explicit {@code @Transactional} needed: this is a single {@code save()} call, and
     * {@code JpaRepository.save()} already commits its own cascade (record + questions +
     * options) atomically — an outer annotation here would be a no-op anyway, since Spring's
     * proxy-based transaction interceptor doesn't apply to a method called via plain
     * self-invocation (`this.persist(...)`) rather than through the bean proxy.
     */
    private ExtractionRecord persist(ManuscriptProcessingTransaction transaction, byte[] pdfBytes,
                                      PaperLanguage paperLanguage, List<QuestionRow> rows,
                                      List<QuestionGroupRow> groups, List<String> extractionNotes) {
        try {
            ExtractionRecord record = new ExtractionRecord();
            record.setTransactionId(transaction.getTransactionId());
            record.setFileName(transaction.getOriginalFileName());
            record.setLanguage(paperLanguage.displayName());
            record.setCreatedBy(transaction.getUploadedBy());
            List<String> reviewNotes = new ArrayList<>(extractionNotes);
            boolean bilingual = paperLanguage == PaperLanguage.BILINGUAL;
            if (bilingual) {
                // Labels are saved as the AI gave them; a mismatch with the script is asked in Paper QC.
                reviewNotes.addAll(ScriptLanguageCheck.apply(rows).notes());
            }
            reviewNotes.addAll(ExtractionConsistencyCheck.check(rows, paperLanguage == PaperLanguage.BILINGUAL));
            reviewNotes.addAll(ExtractionConsistencyCheck.checkGroupHeadings(rows, groups));
            reviewNotes.addAll(ExtractionConsistencyCheck.checkUnderlining(rows));
            reviewNotes.addAll(ExtractionConsistencyCheck.checkNotation(rows));

            // Experimental, opt-in-per-manuscript (design notes) — a crop failure here
            // never fails extraction itself, only leaves that one question's imagePath null.
            try (ImageCropper cropper = transaction.isImageCaptureEnabled() ? new ImageCropper(pdfBytes) : null) {
                Map<String, Integer> groupNumbers = numberGroups(rows, groups);
                addGroups(record, groups, groupNumbers, cropper, transaction.getTransactionId());
                int index = 0;
                for (QuestionRow row : rows) {
                    // A paper that's only partially bilingual can leave Gemini with genuinely no
                    // text to transcribe for one language's slot on a given question (see
                    // ExtractionPromptBuilder's bilingual instruction) — skip that one row rather
                    // than let a NOT NULL violation on "question" roll back the entire batch of
                    // otherwise-successfully-extracted rows.
                    if (row.question() == null || row.question().isBlank()) {
                        log.warn("Skipping question {} ({}) on transaction {} — extraction returned no question text",
                                row.questionNumber(), row.language(), transaction.getTransactionId());
                        reviewNotes.add("Q" + row.questionNumber() + " (" + row.language()
                                + (row.pageNumber() == null ? "" : ", page " + row.pageNumber())
                                + "): no question text was read, so it was not saved — check the scan and add it in Paper QC.");
                        continue;
                    }
                    ExtractedQuestion question = new ExtractedQuestion();
                    question.setSequenceIndex(index++);
                    question.setQuestionNumber(QuestionNumberText.clean(row.questionNumber()));
                    question.setLanguage(row.language());
                    if (bilingual) {
                        question.setScriptLanguage(ScriptLanguageCheck.suggestedLanguage(row));
                    }
                    question.setQuestion(row.question());
                    question.setCorrectAnswer(row.correctAnswer());
                    question.setPageNumber(row.pageNumber());
                    question.setOptions(new ArrayList<>(row.options()));
                    question.setOptionLabels(new ArrayList<>(row.optionLabels()));
                    question.setGroupNumber(row.groupRef() == null ? null : groupNumbers.get(row.groupRef()));
                    question.setLayout(row.layout());
                    question.setPrintColumn(row.column());
                    if (cropper != null) {
                        question.setImagePath(cropper.tryCrop(transaction.getTransactionId(), row));
                    }
                    record.addQuestion(question);
                }
            }
            record.setQuestionCount(record.getQuestions().size());
            if (!reviewNotes.isEmpty()) {
                log.warn("Extraction of transaction {} needs review: {} finding(s)", transaction.getTransactionId(), reviewNotes.size());
                record.setReviewNotes(String.join("\n", reviewNotes));
            }

            return extractionRecordRepository.save(record);
        } catch (Exception e) {
            log.error("Failed to persist extraction record for transaction {}", transaction.getTransactionId(), e);
            return null;
        }
    }

    /**
     * Numbers groups G1, G2, … in the order their first question appears, so numbering reads
     * naturally down the paper. A group no question points at (e.g. a passage Gemini found but
     * didn't link) is still kept — numbered after the linked ones — so it shows up for review
     * instead of being silently dropped.
     */
    private Map<String, Integer> numberGroups(List<QuestionRow> rows, List<QuestionGroupRow> groups) {
        Set<String> defined = new HashSet<>();
        groups.forEach(g -> defined.add(g.groupRef()));
        Map<String, Integer> numbers = new LinkedHashMap<>();
        for (QuestionRow row : rows) {
            if (row.groupRef() != null && defined.contains(row.groupRef())) {
                numbers.putIfAbsent(row.groupRef(), numbers.size() + 1);
            }
        }
        for (QuestionGroupRow group : groups) {
            if (!numbers.containsKey(group.groupRef())) {
                log.warn("Passage/figure group on page {} has no questions linked to it — kept for review",
                        group.pageNumber());
                numbers.put(group.groupRef(), numbers.size() + 1);
            }
        }
        return numbers;
    }

    /** One stored row per group per language; a repeat of the same group + language is ignored. */
    private void addGroups(ExtractionRecord record, List<QuestionGroupRow> groups, Map<String, Integer> groupNumbers,
                           ImageCropper cropper, String transactionId) {
        Set<String> seen = new HashSet<>();
        for (QuestionGroupRow row : groups) {
            int number = groupNumbers.get(row.groupRef());
            if (!seen.add(number + "|" + row.language())) {
                continue;
            }
            ExtractedQuestionGroup group = new ExtractedQuestionGroup();
            group.setGroupNumber(number);
            group.setLanguage(row.language());
            group.setKind(row.kind());
            group.setHeading(row.heading());
            group.setPassageText(row.text());
            group.setPageNumber(row.pageNumber());
            if (cropper != null) {
                group.setImagePath(cropper.tryCropGroupFigure(transactionId, row, number));
            }
            record.addGroup(group);
        }
    }

    /**
     * Renders manuscript pages on demand (cached per page, since several questions on the same
     * page share one render) and crops each detected diagram out of the resulting raster —
     * deliberately simple: no attempt to distinguish a hand-drawn diagram from a printed one, or
     * to refine Gemini's box geometrically. See the design notes on this feature's known
     * accuracy limits.
     */
    private final class ImageCropper implements Closeable {
        private static final float RENDER_DPI = 200f;

        private final PDDocument document;
        private final PDFRenderer renderer;
        private final Map<Integer, BufferedImage> pageCache = new HashMap<>();

        ImageCropper(byte[] pdfBytes) throws IOException {
            this.document = Loader.loadPDF(pdfBytes);
            this.renderer = new PDFRenderer(document);
        }

        /** Returns the stored crop's relative path, or null if nothing was cropped (no image
         * detected, missing page number, or the crop itself failed). */
        String tryCrop(String transactionId, QuestionRow row) {
            if (row.hasImage() == null || !row.hasImage()) {
                return null;
            }
            return tryCropBox(transactionId, row.pageNumber(), row.imageBox(), "question " + row.questionNumber());
        }

        /** A FIGURE group's shared figure — same crop as a single question's diagram. */
        String tryCropGroupFigure(String transactionId, QuestionGroupRow group, int groupNumber) {
            if (!ExtractedQuestionGroup.KIND_FIGURE.equals(group.kind())) {
                return null;
            }
            return tryCropBox(transactionId, group.pageNumber(), group.imageBox(), "group G" + groupNumber);
        }

        private String tryCropBox(String transactionId, Integer pageNumber, QuestionRow.ImageBox box, String label) {
            if (box == null || pageNumber == null) {
                return null;
            }
            int pageIndex = pageNumber - 1;
            if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
                return null;
            }
            try {
                BufferedImage page = pageCache.computeIfAbsent(pageIndex, this::renderPage);
                byte[] png = crop(page, box);
                if (png == null) {
                    return null;
                }
                FileStorageService.StoredFile stored = fileStorageService.storeBytes(png,
                        "manuscripts/" + TenantContext.get() + "/" + transactionId + "/question-images", ".png");
                return stored.relativePath();
            } catch (Exception e) {
                log.warn("Could not crop image for {} on transaction {}: {}", label, transactionId, e.getMessage());
                return null;
            }
        }

        private BufferedImage renderPage(int pageIndex) {
            try {
                return renderer.renderImageWithDPI(pageIndex, RENDER_DPI);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** Clamps Gemini's normalized box to the actual raster bounds before cropping — a
         * slightly out-of-range box (e.g. width pushing past the page edge) is a rounding
         * artifact to tolerate, not a reason to drop the whole crop. */
        private byte[] crop(BufferedImage page, QuestionRow.ImageBox box) throws IOException {
            int pageWidth = page.getWidth();
            int pageHeight = page.getHeight();
            int x = clamp((int) Math.round(box.x() * pageWidth), 0, pageWidth - 1);
            int y = clamp((int) Math.round(box.y() * pageHeight), 0, pageHeight - 1);
            int width = clamp((int) Math.round(box.width() * pageWidth), 1, pageWidth - x);
            int height = clamp((int) Math.round(box.height() * pageHeight), 1, pageHeight - y);
            if (width <= 1 || height <= 1) {
                return null;
            }

            BufferedImage cropped = page.getSubimage(x, y, width, height);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(cropped, "png", out);
            return out.toByteArray();
        }

        private int clamp(int value, int min, int max) {
            return Math.max(min, Math.min(value, max));
        }

        @Override
        public void close() {
            try {
                document.close();
            } catch (IOException e) {
                log.warn("Failed to close manuscript PDF after image capture", e);
            }
        }
    }

    /**
     * Re-fetches a fresh entity rather than mutating/saving a copy the caller has held onto —
     * {@code totalChunks}/{@code completedChunks} are written concurrently through separate
     * fetches while chunks are extracting (see {@link #initializeChunkProgress} and
     * {@link #recordChunkProgress}), so saving a stale in-memory transaction here would silently
     * clobber those fields back to their pre-extraction values.
     */
    private void markStatus(String transactionId, String status, String failureReason) {
        transactionRepository.findById(transactionId).ifPresent(transaction -> {
            transaction.setStatus(status);
            transaction.setFailureReason(failureReason);
            transactionRepository.save(transaction);
        });
    }
}
