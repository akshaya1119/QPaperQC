package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.application.idml.IdmlPageLayout;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PageCountMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlImportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PageCountMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PinnedOptionMasterRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Setup/resolution shared by every jumbling logic (extracted once a second real logic needed it,
 * per this codebase's "don't build the abstraction ahead of time" convention): resolving the
 * imported donor + current Master Content, the Page Count Master budget, deduplicating Bilingual's
 * two rows per question, and slicing questions into their real content pages — the exact chunking
 * {@link com.qpaperqc.backend.application.idml.IdmlTemplateGenerator#generate} itself lays pages
 * out with.
 */
@Component
public class JumblingContextResolver {

    private final IdmlImportBatchRepository idmlImportBatchRepository;
    private final MasterContentBatchRepository masterContentBatchRepository;
    private final PaperConfigMasterRepository paperConfigMasterRepository;
    private final PageCountMasterRepository pageCountMasterRepository;
    private final PinnedOptionMasterRepository pinnedOptionMasterRepository;
    private final JumblingMasterRepository jumblingMasterRepository;

    public JumblingContextResolver(IdmlImportBatchRepository idmlImportBatchRepository,
                                    MasterContentBatchRepository masterContentBatchRepository,
                                    PaperConfigMasterRepository paperConfigMasterRepository,
                                    PageCountMasterRepository pageCountMasterRepository,
                                    PinnedOptionMasterRepository pinnedOptionMasterRepository,
                                    JumblingMasterRepository jumblingMasterRepository) {
        this.pinnedOptionMasterRepository = pinnedOptionMasterRepository;
        this.jumblingMasterRepository = jumblingMasterRepository;
        this.idmlImportBatchRepository = idmlImportBatchRepository;
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.pageCountMasterRepository = pageCountMasterRepository;
    }

    public record Context(
            int questionsPerPage,
            int contentPages,
            List<List<String>> questionSlices,
            Map<String, List<String>> optionLabelsByQuestionNumber,
            int numberWidth,
            Set<String> optionsKeptInPlace,
            boolean lastPageMovable,
            String lastPageNote
    ) {
        public Context(int questionsPerPage, int contentPages, List<List<String>> questionSlices,
                       Map<String, List<String>> optionLabelsByQuestionNumber, int numberWidth) {
            this(questionsPerPage, contentPages, questionSlices, optionLabelsByQuestionNumber, numberWidth, Set.of(), false, null);
        }

        public Context(int questionsPerPage, int contentPages, List<List<String>> questionSlices,
                       Map<String, List<String>> optionLabelsByQuestionNumber, int numberWidth, Set<String> optionsKeptInPlace) {
            this(questionsPerPage, contentPages, questionSlices, optionLabelsByQuestionNumber, numberWidth, optionsKeptInPlace,
                    false, null);
        }

        /** Questions in paper order whose options never move — see {@link #optionsKeptInPlace}. */
        public List<String> optionsKeptInPlaceInOrder() {
            return questionSlices.stream().flatMap(List::stream).filter(optionsKeptInPlace::contains).toList();
        }

        /** The widest option-label set found across every question — the "universe" Logic 3's option
         * reorder validates/chains against; a question with fewer options than this uses the chained
         * order filtered down to what it actually has ({@link PageReorderAlgorithm#filterToPresent}). */
        public List<String> maxOptionLabels() {
            return optionLabelsByQuestionNumber.values().stream()
                    .max(Comparator.comparingInt(List::size))
                    .orElse(List.of());
        }
    }

    /** Used by a logic's {@code generate()} — also guards that the imported corrected file still
     * matches what Master Content currently holds (content having been re-transferred since import
     * would silently desync the two), same check {@code IdmlImportService} runs at import time. */
    @Transactional(readOnly = true)
    public Context resolveForGenerate(String transactionId) {
        IdmlImportBatch importBatch = idmlImportBatchRepository.findTopByTransactionIdOrderByImportedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException(
                        "No corrected IDML has been imported yet for " + transactionId + " — import one first"));

        MasterContentBatch contentBatch = masterContentBatchRepository
                .findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException(
                        "No Master Content has been transferred yet for " + transactionId));

        validateImportStillMatchesContent(importBatch, contentBatch);

        return resolve(contentBatch, importBatch);
    }

    /**
     * Whether the paper is laid out in two columns (single-language, exported as "Two columns"). Its
     * pages are packed by height, so reordering the questions within a page (Logic 2 and 3) could leave
     * a page that no longer fits its two columns — only page reordering and "As Per Excel" are offered.
     */
    @Transactional(readOnly = true)
    public boolean isTwoColumn(String transactionId) {
        return masterContentBatchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .map(b -> "TWO_COLUMN".equals(b.getIdmlColumns()))
                .orElse(false);
    }

    /** Used to re-hydrate an already-generated run for display — no drift check, since that was
     * already enforced when the run was generated. */
    @Transactional(readOnly = true)
    public Context resolveForLatest(String transactionId) {
        MasterContentBatch contentBatch = masterContentBatchRepository
                .findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException(
                        "No Master Content has been transferred yet for " + transactionId));
        return resolve(contentBatch,
                idmlImportBatchRepository.findTopByTransactionIdOrderByImportedAtDesc(transactionId).orElse(null));
    }

    private Context resolve(MasterContentBatch contentBatch, IdmlImportBatch importBatch) {
        PaperConfigMaster paperConfig = paperConfigMasterRepository.findById(contentBatch.getPaperConfigId())
                .orElseThrow(() -> new IllegalStateException(
                        "Paper Config referenced by this batch no longer exists: " + contentBatch.getPaperConfigId()));
        PageCountMaster pageCount = pageCountMasterRepository
                .findByNumberOfQuestionsAndPaperType(paperConfig.getNumberOfQuestions(), paperConfig.getPaperType())
                .orElseThrow(() -> new IllegalArgumentException(
                        "No Page Count Master configured for " + paperConfig.getNumberOfQuestions()
                                + " questions / " + paperConfig.getPaperType()));
        if (pageCount.getQuestionsPerPage() == null) {
            throw new IllegalArgumentException("Page Count Master is missing Questions Per Page");
        }

        // One entry per real question, not per MasterContentQuestion row — a Bilingual paper has
        // two rows per question number (English + Hindi), but IdmlTemplateGenerator paginates the
        // combined, deduplicated question list (see IdmlExportService.buildQuestions()), so
        // pagination here must match that same distinct-question count or the page arithmetic
        // (and therefore every downstream page position) would be wrong for Bilingual papers.
        List<MasterContentQuestion> distinctQuestions = distinctOrderedQuestions(contentBatch.getQuestions());
        List<String> orderedQuestionNumbers = distinctQuestions.stream().map(MasterContentQuestion::getQuestionNumber).toList();
        Map<String, List<String>> optionLabelsByQuestionNumber = optionLabelsByQuestionNumber(distinctQuestions);

        // The pages as the visual-QC reviewer left them (recorded at import) — or, for an import made
        // before pages were recorded, the Page Count Master's fixed questions per page.
        List<List<String>> questionSlices = importedPages(importBatch);
        if (questionSlices == null) {
            int contentPages = IdmlPageLayout.compute(orderedQuestionNumbers.size(), pageCount.getQuestionsPerPage(),
                    pageCount.getExpectedPages()).contentPages();
            questionSlices = sliceQuestionsByPage(orderedQuestionNumbers, pageCount.getQuestionsPerPage(), contentPages);
        }
        int contentPages = questionSlices.size();
        int questionsPerPage = questionSlices.stream().mapToInt(List::size).max().orElse(pageCount.getQuestionsPerPage());
        int numberWidth = orderedQuestionNumbers.stream().mapToInt(String::length).max().orElse(1);

        List<Double> heights = importBatch == null ? null : pageHeights(importBatch.getContentPageHeights(), contentPages);
        int fillPercent = jumblingMasterRepository.findFirstByOrderByCreatedAtAsc()
                .map(JumblingMaster::getLastPageFillPercent).orElse(JumblingMaster.DEFAULT_LAST_PAGE_FILL_PERCENT);
        LastPage lastPage = lastPage(heights, contentPages, fillPercent);

        return new Context(questionsPerPage, contentPages, questionSlices, optionLabelsByQuestionNumber, numberWidth,
                questionsWithPinnedOptions(contentBatch.getQuestions()), lastPage.movable(), lastPage.note());
    }

    /** Questions per content page, in order, from the import — null if the import didn't record pages. */
    private static List<List<String>> importedPages(IdmlImportBatch importBatch) {
        if (importBatch == null || importBatch.getQuestions().isEmpty()
                || importBatch.getQuestions().stream().anyMatch(q -> q.getPageNumber() == null)) {
            return null;
        }
        Map<Integer, List<IdmlImportQuestion>> byPage = new java.util.TreeMap<>();
        for (IdmlImportQuestion q : importBatch.getQuestions()) {
            byPage.computeIfAbsent(q.getPageNumber(), k -> new ArrayList<>()).add(q);
        }
        // One entry per question number, on the page it first appears — the same distinct-question
        // view as the rest of jumbling (a number printed twice, once per language, counts once).
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<List<String>> slices = new ArrayList<>();
        for (List<IdmlImportQuestion> page : byPage.values()) {
            page.sort(Comparator.comparing(q -> q.getPositionOnPage() == null ? 0 : q.getPositionOnPage()));
            List<String> numbers = page.stream().map(IdmlImportQuestion::getQuestionNumber).filter(seen::add).toList();
            if (!numbers.isEmpty()) {
                slices.add(numbers);
            }
        }
        return slices;
    }

    private static List<Double> pageHeights(String csv, int contentPages) {
        if (csv == null || csv.isBlank()) {
            return null;
        }
        List<Double> heights = new ArrayList<>();
        for (String part : csv.split(",")) {
            heights.add(Double.parseDouble(part.trim()));
        }
        return heights.size() == contentPages ? heights : null;
    }

    record LastPage(boolean movable, String note) {
    }

    /**
     * The last content page may be jumbled like the others only when it is about as full as them:
     * its content at least {@code fillPercent}% of the least-filled other content page's. Otherwise
     * (or when the page heights aren't known) it always stays last — a short page in the middle of a
     * booklet looks wrong.
     */
    static LastPage lastPage(List<Double> heights, int contentPages, int fillPercent) {
        if (contentPages < 2) {
            return new LastPage(false, null);
        }
        if (heights == null) {
            return new LastPage(false, "The last content page (page " + contentPages + ") stays last — its fill isn't "
                    + "known for this import (import the QCed file again to let a full last page be jumbled).");
        }
        double last = heights.get(contentPages - 1);
        double leastOther = heights.subList(0, contentPages - 1).stream().mapToDouble(Double::doubleValue).min().orElse(0);
        int percent = leastOther <= 0 ? 0 : (int) Math.round(100 * last / leastOther);
        boolean movable = leastOther > 0 && last >= fillPercent / 100.0 * leastOther;
        return new LastPage(movable, "The last content page (page " + contentPages + ") is " + percent
                + "% as full as the least-filled other page (" + fillPercent + "% needed) — "
                + (movable ? "it can be part of the page rule." : "it stays last and can't be part of the page rule."));
    }

    /**
     * Questions whose options must not be jumbled: any option, in any language, is one of the Pinned
     * Option Master phrases ("All of the above", "Both (A) and (B)", "इनमें से कोई नहीं"…) — such an
     * option refers to the others by position, so moving them would make it wrong. Matched like the
     * Pinned Option QC rule (case-insensitive, exact wording), but also ignoring extra spaces and a
     * closing full stop or danda — "All of the above." is the same option as "All of the above".
     */
    private Set<String> questionsWithPinnedOptions(List<MasterContentQuestion> rows) {
        Set<String> pinned = pinnedOptionMasterRepository.findAll().stream()
                .map(p -> normalizeOption(p.getOptionText()))
                .filter(t -> !t.isEmpty())
                .collect(Collectors.toSet());
        if (pinned.isEmpty()) {
            return Set.of();
        }
        return rows.stream()
                .filter(q -> q.getOptions() != null && q.getOptions().stream().anyMatch(o -> pinned.contains(normalizeOption(o))))
                .map(MasterContentQuestion::getQuestionNumber)
                .collect(Collectors.toUnmodifiableSet());
    }

    static String normalizeOption(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", " ").trim().replaceAll("[.।]+$", "").trim().toLowerCase(java.util.Locale.ROOT);
    }

    private void validateImportStillMatchesContent(IdmlImportBatch importBatch, MasterContentBatch contentBatch) {
        Set<String> imported = importBatch.getQuestions().stream()
                .map(IdmlImportQuestion::getQuestionNumber)
                .collect(Collectors.toSet());
        Set<String> current = contentBatch.getQuestions().stream()
                .map(MasterContentQuestion::getQuestionNumber)
                .collect(Collectors.toSet());
        if (!imported.equals(current)) {
            throw new IllegalStateException(
                    "The imported corrected IDML no longer matches this manuscript's current Master Content "
                            + "(content was re-transferred since import?) — re-import a corrected file before jumbling");
        }
    }

    /** Content page P (1-indexed) = questionNumbers[(P-1)*questionsPerPage : P*questionsPerPage)
     * from the sequenceIndex-ordered, deduplicated list — the exact chunking {@link
     * com.qpaperqc.backend.application.idml.IdmlTemplateGenerator#generate} itself lays pages out
     * with, verified by reading its source rather than assumed. */
    private List<List<String>> sliceQuestionsByPage(List<String> orderedQuestionNumbers, int questionsPerPage, int contentPages) {
        List<List<String>> slices = new ArrayList<>(contentPages);
        for (int page = 0; page < contentPages; page++) {
            int from = page * questionsPerPage;
            int to = Math.min(from + questionsPerPage, orderedQuestionNumbers.size());
            slices.add(orderedQuestionNumbers.subList(from, to));
        }
        return slices;
    }

    /** Bilingual papers have two {@link MasterContentQuestion} rows per question number (English +
     * Hindi); this collapses to one representative row per question number, in {@code
     * sequenceIndex} order of first occurrence — matching {@code IdmlExportService.buildQuestions()}'s
     * own grouping, since that's what actually determined each question's page when the file was
     * generated. Single papers have exactly one row per question number already, so this is a no-op
     * dedup for them. The representative row's own option labels are used regardless of language,
     * since option lettering (A/B/C/D) doesn't vary by language. */
    private List<MasterContentQuestion> distinctOrderedQuestions(List<MasterContentQuestion> rows) {
        Map<String, MasterContentQuestion> byNumber = new LinkedHashMap<>();
        rows.stream()
                .sorted(Comparator.comparingInt(MasterContentQuestion::getSequenceIndex))
                .forEach(q -> byNumber.putIfAbsent(q.getQuestionNumber(), q));
        return List.copyOf(byNumber.values());
    }

    private Map<String, List<String>> optionLabelsByQuestionNumber(List<MasterContentQuestion> distinctQuestions) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (MasterContentQuestion question : distinctQuestions) {
            // A copy, taken while the session is open — the lazy list can't be read once the request's transaction ends.
            result.put(question.getQuestionNumber(), List.copyOf(question.getOptionLabels()));
        }
        return result;
    }
}
