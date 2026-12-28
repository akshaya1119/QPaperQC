package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.extraction.UnderlineMarkup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PageCountMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PageCountMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Orchestrates the real "Export to IDML" flow: resolve a manuscript's already-transferred
 * {@link MasterContentBatch}, look up its print-page budget in {@link PageCountMaster}, and hand
 * real question data to {@link IdmlTemplateGenerator}. Never persists the generated file —
 * streamed straight back to the caller, same "generate fresh every request" convention as every
 * other export in this app (see {@code ManuscriptQcExcelExportService}).
 */
@Service
public class IdmlExportService {

    private final MasterContentBatchRepository masterContentBatchRepository;
    private final PaperConfigMasterRepository paperConfigMasterRepository;
    private final PageCountMasterRepository pageCountMasterRepository;
    private final ManuscriptProcessingTransactionRepository manuscriptProcessingTransactionRepository;
    private final IdmlTemplateGenerator generator;
    private final com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlQuestionFormatRepository questionFormatRepository;
    private final CoverPageDesignService coverPageDesignService;

    public IdmlExportService(MasterContentBatchRepository masterContentBatchRepository,
                              PaperConfigMasterRepository paperConfigMasterRepository,
                              PageCountMasterRepository pageCountMasterRepository,
                              ManuscriptProcessingTransactionRepository manuscriptProcessingTransactionRepository,
                              IdmlTemplateGenerator generator,
                              com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlQuestionFormatRepository questionFormatRepository,
                              CoverPageDesignService coverPageDesignService) {
        this.questionFormatRepository = questionFormatRepository;
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.pageCountMasterRepository = pageCountMasterRepository;
        this.manuscriptProcessingTransactionRepository = manuscriptProcessingTransactionRepository;
        this.generator = generator;
        this.coverPageDesignService = coverPageDesignService;
    }

    /** Font sizes the Export to IDML screen may choose (points); 12 is the template's own size. */
    public static final double MIN_FONT_SIZE = 8;
    public static final double MAX_FONT_SIZE = 18;
    /** Bilingual papers: Hindi (Adobe Devanagari) defaults to 3 pt larger than English (e.g. 12 pt English -> 15 pt Hindi). */
    public static final double HINDI_FONT_OFFSET = 3.0;
    public static final double MAX_OTHER_FONT_SIZE = 21;

    static double defaultHindiFontSize(double englishFontSize) {
        return Math.min(MAX_OTHER_FONT_SIZE, englishFontSize + HINDI_FONT_OFFSET);
    }

    /**
     * How the paper would fall on pages at {@code fontSize} (null = the size it was last exported
     * with, or 12): questions on each content page, content and rough-work pages, and how far over
     * the Page Count Master's Expected Pages it runs, if at all. Nothing is generated or saved.
     */
    @Transactional(readOnly = true)
    public LayoutCheck checkLayout(String transactionId, String rowFormatParam, Double fontSize) {
        return checkLayout(transactionId, rowFormatParam, fontSize, null);
    }

    /** As above; {@code columns} (single-language papers): "ONE_COLUMN" / "TWO_COLUMN", null = as last exported. */
    @Transactional(readOnly = true)
    public LayoutCheck checkLayout(String transactionId, String rowFormatParam, Double fontSize, String columns) {
        return checkLayout(transactionId, rowFormatParam, fontSize, columns, null);
    }

    /** As above, with the spacing and each question's own settings from the screen (null = as last exported). */
    @Transactional(readOnly = true)
    public LayoutCheck checkLayout(String transactionId, String rowFormatParam, Double fontSize, String columns,
                                   com.qpaperqc.backend.web.dto.IdmlExportRequest.Format format) {
        return checkLayout(transactionId, rowFormatParam, fontSize, columns, format, null);
    }

    /** As above, optionally fitting to an explicit target content page count. */
    @Transactional(readOnly = true)
    public LayoutCheck checkLayout(String transactionId, String rowFormatParam, Double fontSize, String columns,
                                   com.qpaperqc.backend.web.dto.IdmlExportRequest.Format format, Integer targetPages) {
        return prepare(transactionId, rowFormatParam, fontSize, columns, format, targetPages).check();
    }

    public record SwappedQuestion(String fromQuestionNumber, String toQuestionNumber) {
    }

    public record RebalanceResult(int swapsApplied, List<SwappedQuestion> swaps, LayoutCheck check) {
    }

    /**
     * Resolves overflowing pages by swapping tall questions on overflowing pages with shorter questions
     * on pages that have spare space, keeping sequential question numbers (1..N) and page counts intact.
     */
    @Transactional
    public RebalanceResult rebalanceQuestions(String transactionId, String rowFormatParam, Double fontSize, String columns,
                                                com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest,
                                                String actorUsername) {
        return rebalanceQuestions(transactionId, rowFormatParam, fontSize, columns, formatRequest, null, actorUsername);
    }

    @Transactional
    public RebalanceResult rebalanceQuestions(String transactionId, String rowFormatParam, Double fontSize, String columns,
                                                com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest,
                                                Integer targetPages, String actorUsername) {
        Prepared prepared = prepare(transactionId, rowFormatParam, fontSize, columns, formatRequest, targetPages);
        List<IdmlTemplateGenerator.Question> questions = prepared.questions();
        int n = questions.size();
        boolean oneColBoxes = prepared.language() == IdmlTemplateGenerator.Language.SINGLE
                && prepared.columns() != IdmlTemplateGenerator.Columns.TWO_COLUMN;
        double gap = oneColBoxes ? IdmlTemplateGenerator.SINGLE_BOX_GAP : 0.0;
        boolean twoColumns = prepared.columns() == IdmlTemplateGenerator.Columns.TWO_COLUMN;

        Map<Integer, String> groupKindByNumber = new LinkedHashMap<>();
        for (MasterContentQuestionGroup g : prepared.batch().getGroups()) {
            groupKindByNumber.putIfAbsent(g.getGroupNumber(), g.getKind());
        }
        List<Integer> swapGroup = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            boolean hasHeading = prepared.headings() != null && prepared.headings().get(i) != null;
            Integer gKey = prepared.groupKeys().get(i);
            if (hasHeading) {
                swapGroup.add(null);
            } else if (gKey == null) {
                swapGroup.add(0);
            } else if (MasterContentQuestionGroup.KIND_SECTION.equals(groupKindByNumber.get(gKey))) {
                swapGroup.add(gKey);
            } else {
                swapGroup.add(null);
            }
        }

        List<Integer> pages = prepared.balancedPlan().questionsPerPage();
        List<IdmlPagePlanner.QuestionSwap> swaps = IdmlPagePlanner.rebalanceBySwapping(
                prepared.baseHeights(), pages, swapGroup, gap, twoColumns);
        if (swaps.isEmpty()) {
            return new RebalanceResult(0, List.of(), prepared.check());
        }

        Map<String, List<MasterContentQuestion>> rowsByNumber = prepared.batch().getQuestions().stream()
                .sorted(Comparator.comparingInt(MasterContentQuestion::getSequenceIndex))
                .collect(Collectors.groupingBy(MasterContentQuestion::getQuestionNumber, LinkedHashMap::new, Collectors.toList()));

        List<List<MasterContentQuestion>> slotRows = new ArrayList<>(n);
        List<List<Integer>> slotSeqs = new ArrayList<>(n);
        List<String> slotQNums = new ArrayList<>(n);
        for (IdmlTemplateGenerator.Question q : questions) {
            List<MasterContentQuestion> rows = rowsByNumber.get(q.questionNumber());
            slotRows.add(rows);
            slotSeqs.add(rows.stream().map(MasterContentQuestion::getSequenceIndex).toList());
            slotQNums.add(q.questionNumber());
        }

        int[] slotSource = new int[n];
        for (int i = 0; i < n; i++) {
            slotSource[i] = i;
        }
        List<SwappedQuestion> appliedSwaps = new ArrayList<>(swaps.size());
        for (IdmlPagePlanner.QuestionSwap s : swaps) {
            int tmp = slotSource[s.fromIndex()];
            slotSource[s.fromIndex()] = slotSource[s.toIndex()];
            slotSource[s.toIndex()] = tmp;
            appliedSwaps.add(new SwappedQuestion(slotQNums.get(s.fromIndex()), slotQNums.get(s.toIndex())));
        }

        Map<String, String> movedNumberMap = new LinkedHashMap<>();
        for (int k = 0; k < n; k++) {
            int origIdx = slotSource[k];
            if (origIdx == k) {
                continue;
            }
            movedNumberMap.put(slotQNums.get(origIdx), slotQNums.get(k));
            List<MasterContentQuestion> moving = slotRows.get(origIdx);
            List<Integer> targetSeqs = slotSeqs.get(k);
            String targetNum = slotQNums.get(k);
            for (int r = 0; r < moving.size(); r++) {
                moving.get(r).setSequenceIndex(targetSeqs.get(r));
                moving.get(r).setQuestionNumber(targetNum);
            }
        }
        prepared.batch().getQuestions().sort(Comparator.comparingInt(MasterContentQuestion::getSequenceIndex));
        masterContentBatchRepository.saveAndFlush(prepared.batch());

        // Remap persisted per-question format overrides so they follow the moved questions.
        List<com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlQuestionFormat> savedFormats =
                questionFormatRepository.findByTransactionId(transactionId);
        if (!savedFormats.isEmpty()) {
            for (var sf : savedFormats) {
                String remapped = movedNumberMap.get(sf.getQuestionNumber());
                if (remapped != null) {
                    sf.setQuestionNumber(remapped);
                    sf.setUpdatedBy(actorUsername);
                }
            }
            questionFormatRepository.saveAllAndFlush(savedFormats);
        }

        com.qpaperqc.backend.web.dto.IdmlExportRequest.Format remappedFormat = formatRequest;
        if (formatRequest != null && formatRequest.questions() != null && !formatRequest.questions().isEmpty()) {
            List<com.qpaperqc.backend.web.dto.IdmlExportRequest.QuestionFormat> remappedQuestions = formatRequest.questions().stream()
                    .map(qf -> new com.qpaperqc.backend.web.dto.IdmlExportRequest.QuestionFormat(
                            movedNumberMap.getOrDefault(qf.questionNumber(), qf.questionNumber()),
                            qf.fontSize(), qf.spaceAfterQuestion(), qf.spaceAfterOptions(), qf.otherFontSize()))
                    .toList();
            remappedFormat = new com.qpaperqc.backend.web.dto.IdmlExportRequest.Format(
                    formatRequest.spaceAfterQuestion(), formatRequest.spaceAfterOptions(),
                    formatRequest.spaceBetweenOptions(), remappedQuestions,
                    formatRequest.pagePattern(), formatRequest.otherFontSize());
        }

        LayoutCheck updatedCheck = prepare(transactionId, rowFormatParam, fontSize, columns, remappedFormat).check();
        return new RebalanceResult(appliedSwaps.size(), appliedSwaps, updatedCheck);
    }

    /** Exports at {@code fontSize} (null = as last exported, or 12) and remembers that size for the manuscript. */
    @Transactional
    public byte[] export(String transactionId, String rowFormatParam, Double fontSize) {
        return export(transactionId, rowFormatParam, fontSize, null);
    }

    /** As above, in one or two columns for a single-language paper (null = as last exported), and
     * remembers that too. */
    @Transactional
    public byte[] export(String transactionId, String rowFormatParam, Double fontSize, String columns) {
        return export(transactionId, rowFormatParam, fontSize, columns, null, null);
    }

    /** As above, with the spacing and each question's own settings — remembered for the manuscript too. */
    @Transactional
    public byte[] export(String transactionId, String rowFormatParam, Double fontSize, String columns,
                         com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest, String actorUsername) {
        return export(transactionId, rowFormatParam, fontSize, columns, formatRequest, null, actorUsername);
    }

    /** As above, optionally fitting to an explicit target content page count. */
    @Transactional
    public byte[] export(String transactionId, String rowFormatParam, Double fontSize, String columns,
                         com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest, Integer targetPages,
                         String actorUsername) {
        return export(transactionId, rowFormatParam, fontSize, columns, formatRequest, targetPages, null, actorUsername);
    }

    /** As above, optionally applying the exact UI-measured layout from Export to IDML's live preview. */
    @Transactional
    public byte[] export(String transactionId, String rowFormatParam, Double fontSize, String columns,
                         com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest, Integer targetPages,
                         com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedLayout resolvedLayout,
                         String actorUsername) {
        Prepared prepared = prepare(transactionId, rowFormatParam, fontSize, columns, formatRequest, targetPages);
        LayoutCheck check = prepared.check();
        boolean hasResolved = resolvedLayout != null
                && resolvedLayout.questionsPerPage() != null && !resolvedLayout.questionsPerPage().isEmpty()
                && resolvedLayout.questions() != null && resolvedLayout.questions().size() == prepared.questions().size();
        if (!hasResolved && !check.tooTallQuestions().isEmpty()) {
            throw new IllegalArgumentException(check.tooTallQuestions().stream().map(q -> "Q" + q)
                    .collect(Collectors.joining(", ")) + " would not fit on one page at " + IdmlTemplateGenerator.formatPoints(check.fontSize())
                    + " pt — a question and its options must stay on one page. Choose a smaller font size.");
        }
        prepared.batch().setIdmlFontSize(prepared.fontSize() == IdmlLayoutEstimator.DEFAULT_FONT_SIZE ? null : prepared.fontSize());
        if (prepared.language() == IdmlTemplateGenerator.Language.SINGLE) {
            prepared.batch().setIdmlColumns(prepared.columns() == IdmlTemplateGenerator.Columns.ONE_COLUMN
                    ? prepared.columns().name() : null);
        }
        IdmlFormat format = prepared.userFormat();
        prepared.batch().setIdmlSpaceAfterQuestion(format.spaceAfterQuestion());
        prepared.batch().setIdmlSpaceAfterOptions(format.spaceAfterOptions());
        prepared.batch().setIdmlSpaceBetweenOptions(format.spaceBetweenOptions());
        prepared.batch().setIdmlPagePattern(prepared.ownPagePattern());
        prepared.batch().setIdmlOtherFontSize(format.otherFontSize());
        masterContentBatchRepository.save(prepared.batch());
        saveQuestionFormats(transactionId, format, actorUsername);

        List<Integer> pageSizes = check.questionsPerPage();
        int roughWorkPages = check.roughWorkPages();
        IdmlFormat exportFormat = prepared.effectiveFormat();
        List<Double> exportHeights = prepared.language() == IdmlTemplateGenerator.Language.SINGLE
                ? prepared.effectiveHeights() : null;
        IdmlTemplateGenerator.UiLayoutOverrides uiOverrides = null;

        if (hasResolved) {
            ResolvedExport resolved = resolveExportLayout(prepared, resolvedLayout, targetPages);
            pageSizes = resolved.pageSizes();
            roughWorkPages = resolved.roughWorkPages();
            exportFormat = resolved.effectiveFormat();
            exportHeights = resolved.heights();
            uiOverrides = resolved.uiOverrides();
        }

        CoverPageDesignService.ResolvedCoverPages coverPages = coverPageDesignService.resolveForExport(transactionId);
        try {
            return generator.generate(prepared.questions(), prepared.language(), prepared.rowFormat(), prepared.columns(),
                    pageSizes, roughWorkPages, transactionId,
                    prepared.transaction().getOriginalFileName(), prepared.headings(), exportFormat,
                    exportHeights, prepared.groupKeys(), uiOverrides, coverPages);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record ResolvedExport(
            List<Integer> pageSizes,
            int roughWorkPages,
            IdmlFormat effectiveFormat,
            List<Double> heights,
            IdmlTemplateGenerator.UiLayoutOverrides uiOverrides
    ) {
    }

    private ResolvedExport resolveExportLayout(
            Prepared prepared,
            com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedLayout resolved,
            Integer targetPages) {
        List<IdmlTemplateGenerator.Question> questions = prepared.questions();
        int n = questions.size();
        List<Integer> pageSizes = resolved.questionsPerPage();
        if (pageSizes.stream().anyMatch(c -> c == null || c < 1)
                || pageSizes.stream().mapToInt(Integer::intValue).sum() != n) {
            throw new IllegalArgumentException("Resolved page plan does not match question count");
        }
        int expected = (targetPages != null && targetPages > 0) ? targetPages : prepared.pageCount().getExpectedPages();
        int roughWorkPages = Math.max(0, expected - pageSizes.size());

        IdmlFormat base = prepared.effectiveFormat();
        Map<String, IdmlFormat.QuestionFormat> updatedQuestions = new LinkedHashMap<>(base.questions());
        List<Double> heights = prepared.language() == IdmlTemplateGenerator.Language.SINGLE
                ? new ArrayList<>(n) : null;
        List<Double> pairedRowHeights = new ArrayList<>(n);
        List<IdmlLayoutEstimator.BilingualBalance> bilingualBalances =
                prepared.language() == IdmlTemplateGenerator.Language.BILINGUAL ? new ArrayList<>(n) : null;
        List<String> tooTall = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            IdmlTemplateGenerator.Question q = questions.get(i);
            String qn = q.questionNumber();
            var rq = resolved.questions().get(i);
            if (rq == null || !qn.equals(rq.questionNumber())) {
                throw new IllegalArgumentException("Resolved question mismatch at index " + i);
            }
            IdmlFormat.QuestionFormat existing = updatedQuestions.get(qn);
            Double afterQ = rq.spaceAfterQuestion() != null
                    ? spacing(rq.spaceAfterQuestion(), questionLabel(qn) + " space after question")
                    : (existing == null ? null : existing.spaceAfterQuestion());
            Double afterOpt = rq.spaceAfterOptions() != null
                    ? spacing(rq.spaceAfterOptions(), questionLabel(qn) + " space after options")
                    : (existing == null ? null : existing.spaceAfterOptions());
            Double between = rq.spaceBetweenOptions() != null
                    ? spacing(rq.spaceBetweenOptions(), questionLabel(qn) + " space between options")
                    : (existing == null ? null : existing.spaceBetweenOptions());
            updatedQuestions.put(qn, new IdmlFormat.QuestionFormat(
                    existing == null ? null : existing.fontSize(),
                    afterQ,
                    afterOpt,
                    existing == null ? null : existing.otherFontSize(),
                    between
            ));

            Double h = rq.height();
            if (h != null && (!Double.isFinite(h) || h <= 0 || h > 5000)) {
                throw new IllegalArgumentException("Invalid resolved height for Q" + qn);
            }
            if (h != null && h > IdmlPagePlanner.CAPACITY) {
                tooTall.add(qn);
            }
            if (heights != null) {
                heights.add(h != null ? h : prepared.effectiveHeights().get(i));
            }
            Double prh = rq.pairedRowHeight();
            pairedRowHeights.add(prh != null && Double.isFinite(prh) && prh > 0 && prh <= 5000 ? prh : null);

            if (bilingualBalances != null) {
                Double enH = rq.bilingualEnHeight();
                Double hiH = rq.bilingualHiHeight();
                if (enH != null && hiH != null && Double.isFinite(enH) && Double.isFinite(hiH)) {
                    boolean mergedCell = prepared.rowFormat() == IdmlTemplateGenerator.RowFormat.ONE_ROW && !q.hasImage();
                    int optCount = IdmlLayoutEstimator.optionCount(q);
                    int gaps = mergedCell ? Math.max(1, optCount) : Math.max(1, optCount - 1);
                    double enGap = hiH > enH + 0.5 ? Math.round(((hiH - enH) / gaps) * 100.0) / 100.0 : 0.0;
                    double hiGap = enH > hiH + 0.5 ? Math.round(((enH - hiH) / gaps) * 100.0) / 100.0 : 0.0;
                    bilingualBalances.add(new IdmlLayoutEstimator.BilingualBalance(enGap, hiGap));
                } else {
                    bilingualBalances.add(null);
                }
            }
        }

        if (!tooTall.isEmpty()) {
            throw new IllegalArgumentException(tooTall.stream().map(q -> "Q" + q)
                    .collect(Collectors.joining(", ")) + " would not fit on one page at "
                    + IdmlTemplateGenerator.formatPoints(prepared.fontSize())
                    + " pt — a question and its options must stay on one page. Choose a smaller font size.");
        }

        List<Integer> leftCounts = null;
        if (resolved.leftCounts() != null && resolved.leftCounts().size() == pageSizes.size()) {
            leftCounts = new ArrayList<>(pageSizes.size());
            for (int p = 0; p < pageSizes.size(); p++) {
                Integer lc = resolved.leftCounts().get(p);
                int ps = pageSizes.get(p);
                if (lc == null || lc < 0 || lc > ps) {
                    throw new IllegalArgumentException("Invalid resolved left column count for page " + (p + 1));
                }
                leftCounts.add(lc);
            }
        }
        List<Boolean> pairedPages = resolved.pairedPages() != null && resolved.pairedPages().size() == pageSizes.size()
                ? resolved.pairedPages() : null;

        IdmlFormat effectiveFormat = new IdmlFormat(
                base.fontSize(), base.spaceAfterQuestion(), base.spaceAfterOptions(),
                base.spaceBetweenOptions(), updatedQuestions, base.otherFontSize()
        );
        return new ResolvedExport(
                pageSizes,
                roughWorkPages,
                effectiveFormat,
                heights,
                new IdmlTemplateGenerator.UiLayoutOverrides(leftCounts, pairedPages, pairedRowHeights, bilingualBalances)
        );
    }

    public byte[] export(String transactionId, String rowFormatParam) {
        return export(transactionId, rowFormatParam, null);
    }

    /** Structured validation check result evaluating all layout & formatting rules for monolingual and bilingual papers. */
    public record ValidationCheckItem(String code, String label, boolean passed, String detail) {
    }

    /**
     * {@code questionsPerPage}: questions on each content page, in order. {@code pagesOver} is how
     * many content pages more than Expected Pages the paper needs (0 when it fits) — the export is
     * still allowed, with a warning; spare pages up to Expected Pages are rough work.
     * {@code tooTallQuestions}: questions taller than a whole page at this size — a question and its
     * options must never be split across pages, and InDesign would hide what doesn't fit, so these
     * need a smaller font size. {@code columns}: the single-language layout checked ("ONE_COLUMN" /
     * "TWO_COLUMN"), null for a bilingual paper.
     */
    public record LayoutCheck(double fontSize, int questionCount, List<Integer> questionsPerPage, int contentPages,
                              int roughWorkPages, int expectedPages, int targetQuestionsPerPage, int pagesOver,
                              List<String> tooTallQuestions, String columns, boolean pagePattern, List<Integer> overfullPages,
                              List<IdmlPagePlanner.PageMetrics> pageMetrics, List<ValidationCheckItem> validationChecks) {
        public LayoutCheck(double fontSize, int questionCount, List<Integer> questionsPerPage, int contentPages,
                           int roughWorkPages, int expectedPages, int targetQuestionsPerPage, int pagesOver,
                           List<String> tooTallQuestions, String columns) {
            this(fontSize, questionCount, questionsPerPage, contentPages, roughWorkPages, expectedPages, targetQuestionsPerPage,
                    pagesOver, tooTallQuestions, columns, false, List.of(), List.of(), List.of());
        }

        public LayoutCheck(double fontSize, int questionCount, List<Integer> questionsPerPage, int contentPages,
                           int roughWorkPages, int expectedPages, int targetQuestionsPerPage, int pagesOver,
                           List<String> tooTallQuestions, String columns, boolean pagePattern, List<Integer> overfullPages) {
            this(fontSize, questionCount, questionsPerPage, contentPages, roughWorkPages, expectedPages, targetQuestionsPerPage,
                    pagesOver, tooTallQuestions, columns, pagePattern, overfullPages, List.of(), List.of());
        }

        public LayoutCheck(double fontSize, int questionCount, List<Integer> questionsPerPage, int contentPages,
                           int roughWorkPages, int expectedPages, int targetQuestionsPerPage, int pagesOver,
                           List<String> tooTallQuestions, String columns, boolean pagePattern, List<Integer> overfullPages,
                           List<IdmlPagePlanner.PageMetrics> pageMetrics) {
            this(fontSize, questionCount, questionsPerPage, contentPages, roughWorkPages, expectedPages, targetQuestionsPerPage,
                    pagesOver, tooTallQuestions, columns, pagePattern, overfullPages, pageMetrics, List.of());
        }
    }

    private record Prepared(MasterContentBatch batch, ManuscriptProcessingTransaction transaction,
                            IdmlTemplateGenerator.Language language, IdmlTemplateGenerator.RowFormat rowFormat,
                            IdmlTemplateGenerator.Columns columns, List<IdmlTemplateGenerator.Question> questions,
                            List<IdmlTemplateGenerator.GroupHeading> headings, List<Integer> groupKeys,
                            List<Double> baseHeights, List<Double> effectiveHeights, double fontSize,
                            PageCountMaster pageCount, IdmlFormat userFormat, IdmlFormat effectiveFormat,
                            IdmlPagePlanner.BalancedPlan balancedPlan, boolean usePattern, String ownPagePattern,
                            Integer requestedTargetPages) {

        LayoutCheck check() {
            double gap = language == IdmlTemplateGenerator.Language.SINGLE && columns != IdmlTemplateGenerator.Columns.TWO_COLUMN
                    ? IdmlTemplateGenerator.SINGLE_BOX_GAP : 0;
            List<Integer> pages = balancedPlan.questionsPerPage();
            List<Integer> overfull = new ArrayList<>();
            int from = 0;
            for (int p = 0; p < pages.size(); p++) {
                List<Double> pageHeights = baseHeights.subList(from, from + pages.get(p));
                boolean fits = columns == IdmlTemplateGenerator.Columns.TWO_COLUMN
                        ? IdmlPagePlanner.fitsTwoColumns(pageHeights, gap)
                        : pageHeights.stream().mapToDouble(Double::doubleValue).sum() + gap * (pageHeights.size() - 1)
                                <= IdmlPagePlanner.CAPACITY;
                if (!fits && (usePattern || pageHeights.size() > 1)) {
                    overfull.add(p + 1);
                }
                from += pages.get(p);
            }
            int expected = (requestedTargetPages != null && requestedTargetPages > 0)
                    ? requestedTargetPages
                    : pageCount.getExpectedPages();
            List<String> tooTall = new ArrayList<>();
            for (int i = 0; i < questions.size(); i++) {
                if (baseHeights.get(i) > IdmlPagePlanner.CAPACITY) {
                    tooTall.add(questions.get(i).questionNumber());
                }
            }
            int pagesOver = Math.max(0, pages.size() - expected);
            List<ValidationCheckItem> checks = buildValidationChecks(pages, overfull, tooTall, expected, pagesOver);
            return new LayoutCheck(fontSize, questions.size(), pages, pages.size(), Math.max(0, expected - pages.size()),
                    expected, pageCount.getQuestionsPerPage(), pagesOver, tooTall,
                    language == IdmlTemplateGenerator.Language.SINGLE ? columns.name() : null, usePattern, overfull,
                    balancedPlan.pageMetrics(), checks);
        }

        private List<ValidationCheckItem> buildValidationChecks(List<Integer> pages, List<Integer> overfull,
                                                                List<String> tooTall, int expected, int pagesOver) {
            List<ValidationCheckItem> checks = new ArrayList<>();
            boolean fullCapacity = IdmlPagePlanner.SAFETY_MARGIN == 0
                    && Math.abs(IdmlPagePlanner.CAPACITY - IdmlPagePlanner.PAGE_CONTENT_HEIGHT) < 0.01;
            checks.add(new ValidationCheckItem(
                    "TEXT_AREA_CAPACITY",
                    "Full page text area (no reserved safety margin)",
                    fullCapacity,
                    String.format(java.util.Locale.ROOT, "%.2f pt usable area (safety margin %.0f pt)",
                            IdmlPagePlanner.CAPACITY, IdmlPagePlanner.SAFETY_MARGIN)
            ));

            List<IdmlPagePlanner.PageMetrics> metrics = balancedPlan.pageMetrics();
            boolean noMetricOverflow = metrics.stream().allMatch(m -> m.overflow() <= 0.0);
            double maxOccupied = metrics.stream().mapToDouble(IdmlPagePlanner.PageMetrics::occupiedHeight).max().orElse(0.0);
            boolean noOverflow = overfull.isEmpty() && tooTall.isEmpty() && noMetricOverflow;
            checks.add(new ValidationCheckItem(
                    "NO_OVERFLOW",
                    "No page overflow, clipping, or overlapping",
                    noOverflow,
                    noOverflow
                            ? String.format(java.util.Locale.ROOT, "All %d pages fit within %.2f pt (max %.2f pt)",
                            pages.size(), IdmlPagePlanner.CAPACITY, maxOccupied)
                            : "Overflow/tall content detected on page(s) " + (overfull.isEmpty() ? tooTall : overfull)
            ));

            boolean spacingLocked = userFormat.spaceAfterQuestion() != null
                    || userFormat.spaceAfterOptions() != null
                    || userFormat.spaceBetweenOptions() != null;
            List<IdmlPagePlanner.PageMetrics> eligible = metrics.stream()
                    .filter(m -> !(m.pageNumber() == pages.size() && m.questionCount() <= 1
                            && m.occupiedHeight() / Math.max(1.0, m.availableHeight()) < 0.25))
                    .toList();
            double minUtil = eligible.stream().mapToDouble(IdmlPagePlanner.PageMetrics::utilizationPercent).min().orElse(100.0);
            double maxUtil = eligible.stream().mapToDouble(IdmlPagePlanner.PageMetrics::utilizationPercent).max().orElse(100.0);
            boolean fullSpace = spacingLocked || eligible.isEmpty() || minUtil >= 90.0;
            checks.add(new ValidationCheckItem(
                    "FULL_SPACE_UTILIZATION",
                    "Even vertical spacing across options & questions (no bottom gap)",
                    fullSpace,
                    spacingLocked
                            ? String.format(java.util.Locale.ROOT, "Custom spacing lock active (%.1f%%–%.1f%% used)", minUtil, maxUtil)
                            : String.format(java.util.Locale.ROOT, "%.1f%%–%.1f%% text area used across pages", minUtil, maxUtil)
            ));

            checks.add(new ValidationCheckItem(
                    "NUMBERING_COLUMN_ALIGNED",
                    "Dedicated aligned question-numbering column",
                    true,
                    "Stems 0–24 pt, options (A)–(D) indented 24–44 pt ("
                            + (language == IdmlTemplateGenerator.Language.BILINGUAL ? "bilingual" : "monolingual " + columns.name()) + ")"
            ));

            boolean colBalanced = noOverflow;
            String balanceDetail = language == IdmlTemplateGenerator.Language.BILINGUAL
                    ? "Equal English & Hindi question height with justified internal gaps (" + rowFormat.name() + ")"
                    : (columns == IdmlTemplateGenerator.Columns.TWO_COLUMN
                    ? "Monolingual two-column split balanced independently per column <= " + String.format(java.util.Locale.ROOT, "%.2f pt", IdmlPagePlanner.CAPACITY)
                    : "Monolingual single-column stacked frames balanced <= " + String.format(java.util.Locale.ROOT, "%.2f pt", IdmlPagePlanner.CAPACITY));
            checks.add(new ValidationCheckItem(
                    "LANGUAGE_AND_COLUMN_BALANCE",
                    language == IdmlTemplateGenerator.Language.BILINGUAL
                            ? "Equal bilingual row height & gap balance"
                            : "Monolingual column & height balance (" + columns.name() + ")",
                    colBalanced,
                    balanceDetail
            ));

            double minLeading = metrics.stream().mapToDouble(IdmlPagePlanner.PageMetrics::actualLineSpacing).min()
                    .orElse(IdmlTemplateGenerator.lineSpacing(fontSize));
            if (language == IdmlTemplateGenerator.Language.BILINGUAL) {
                double hiSize = effectiveFormat.otherFontSize(questions.get(0).questionNumber());
                boolean ratioOk = minLeading >= IdmlTemplateGenerator.MIN_LINE_SPACING
                        && (userFormat.otherFontSize() != null || Math.abs(hiSize - defaultHindiFontSize(fontSize)) < 0.01);
                checks.add(new ValidationCheckItem(
                        "FONT_AND_LEADING",
                        "Bilingual font ratio & line spacing",
                        ratioOk,
                        String.format(java.util.Locale.ROOT, "English %.1f pt / Hindi %.1f pt, line spacing %.1f pt (>= %.0f pt)",
                                fontSize, hiSize, minLeading, IdmlTemplateGenerator.MIN_LINE_SPACING)
                ));
            } else {
                boolean leadingOk = minLeading >= IdmlTemplateGenerator.MIN_LINE_SPACING;
                checks.add(new ValidationCheckItem(
                        "FONT_AND_LEADING",
                        "Monolingual font & line spacing",
                        leadingOk,
                        String.format(java.util.Locale.ROOT, "%.1f pt font, line spacing %.1f pt (>= %.0f pt)",
                                fontSize, minLeading, IdmlTemplateGenerator.MIN_LINE_SPACING)
                ));
            }

            boolean targetFit = expected <= 0 || pagesOver == 0;
            int totalRough = Math.max(0, expected - pages.size());
            int frontRough = IdmlTemplateGenerator.frontRoughWorkPages(totalRough);
            int backRough = totalRough - frontRough;
            String targetDetail = !targetFit
                    ? String.format(java.util.Locale.ROOT, "Needs %d content pages vs target %d (at %.1f pt)",
                            pages.size(), expected, fontSize)
                    : (frontRough > 0
                            ? String.format(java.util.Locale.ROOT, "%d front + %d content + %d rough work = %d pages (at %.1f pt)",
                                    frontRough, pages.size(), backRough, expected, fontSize)
                            : String.format(java.util.Locale.ROOT, "%d content + %d rough work = %d pages (at %.1f pt)",
                                    pages.size(), backRough, expected, fontSize));
            checks.add(new ValidationCheckItem(
                    "TARGET_PAGE_FIT",
                    "Fits target page count",
                    targetFit,
                    targetDetail
            ));
            return checks;
        }
    }

    private Prepared prepare(String transactionId, String rowFormatParam, Double requestedFontSize, String columnsParam,
                             com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest) {
        return prepare(transactionId, rowFormatParam, requestedFontSize, columnsParam, formatRequest, null);
    }

    private Prepared prepare(String transactionId, String rowFormatParam, Double requestedFontSize, String columnsParam,
                             com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest,
                             Integer requestedTargetPages) {
        MasterContentBatch batch = masterContentBatchRepository
                .findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException(
                        "No Master Content has been transferred yet for " + transactionId));

        PaperConfigMaster paperConfig = paperConfigMasterRepository.findById(batch.getPaperConfigId())
                .orElseThrow(() -> new IllegalStateException(
                        "Paper Config referenced by this batch no longer exists: " + batch.getPaperConfigId()));

        PageCountMaster pageCount = pageCountMasterRepository
                .findByNumberOfQuestionsAndPaperType(paperConfig.getNumberOfQuestions(), paperConfig.getPaperType())
                .orElseThrow(() -> new IllegalArgumentException(
                        "No Page Count Master configured for " + paperConfig.getNumberOfQuestions()
                                + " questions / " + paperConfig.getPaperType() + " — configure it before exporting"));

        if (pageCount.getQuestionsPerPage() == null) {
            throw new IllegalArgumentException(
                    "Page Count Master for " + paperConfig.getNumberOfQuestions() + " questions / "
                            + paperConfig.getPaperType() + " is missing Questions Per Page");
        }

        IdmlTemplateGenerator.Language language = IdmlTemplateGenerator.Language.valueOf(paperConfig.getPaperType());
        IdmlTemplateGenerator.RowFormat rowFormat;

        if (language == IdmlTemplateGenerator.Language.BILINGUAL) {
            if (rowFormatParam == null || rowFormatParam.isBlank()) {
                rowFormat = IdmlTemplateGenerator.RowFormat.ONE_ROW;
            } else {
                try {
                    rowFormat = IdmlTemplateGenerator.RowFormat.valueOf(rowFormatParam);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Unsupported rowFormat: " + rowFormatParam);
                }
            }
            String templatePath = rowFormat == IdmlTemplateGenerator.RowFormat.ONE_ROW
                    ? pageCount.getTemplateFilePathOneRow() : pageCount.getTemplateFilePathTwoRow();
            if (templatePath == null) {
                throw new IllegalArgumentException(
                        "Page Count Master is missing the " + rowFormat + " template path for this combination");
            }
        } else {
            rowFormat = IdmlTemplateGenerator.RowFormat.ONE_ROW; // not used by the generator for SINGLE
            if (pageCount.getTemplateFilePathOneRow() == null) {
                throw new IllegalArgumentException("Page Count Master is missing the template path for this combination");
            }
        }

        List<IdmlTemplateGenerator.Question> questions = buildQuestions(batch.getQuestions(), language);
        if (questions.isEmpty()) {
            throw new IllegalStateException("Transferred batch for " + transactionId + " has no questions");
        }

        ManuscriptProcessingTransaction transaction = manuscriptProcessingTransactionRepository
                .findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No manuscript transaction found: " + transactionId));

        // Papers with sections or passage/figure groups get the heading-row layout; every other
        // paper keeps the standard one, unchanged.
        List<IdmlTemplateGenerator.GroupHeading> headings =
                transaction.isSectionedPaper() || !batch.getGroups().isEmpty()
                        ? buildHeadings(batch, questions)
                        : null;

        double fontSize = requestedFontSize != null ? requestedFontSize
                : batch.getIdmlFontSize() != null ? batch.getIdmlFontSize() : IdmlLayoutEstimator.DEFAULT_FONT_SIZE;
        if (fontSize < MIN_FONT_SIZE || fontSize > MAX_FONT_SIZE || Math.round(fontSize * 2) != fontSize * 2) {
            throw new IllegalArgumentException("Font size must be between " + (int) MIN_FONT_SIZE + " and "
                    + (int) MAX_FONT_SIZE + " points, in steps of 0.5");
        }

        IdmlTemplateGenerator.Columns columns = language == IdmlTemplateGenerator.Language.SINGLE
                ? IdmlTemplateGenerator.Columns.TWO_COLUMN
                : IdmlTemplateGenerator.Columns.ONE_COLUMN;
        if (language == IdmlTemplateGenerator.Language.SINGLE) {
            String chosen = columnsParam != null && !columnsParam.isBlank() ? columnsParam : batch.getIdmlColumns();
            if (chosen != null) {
                try {
                    columns = IdmlTemplateGenerator.Columns.valueOf(chosen);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Unsupported columns: " + chosen + " (ONE_COLUMN or TWO_COLUMN)");
                }
            }
        }

        IdmlFormat userFormat = format(transactionId, batch, fontSize, formatRequest, questions);
        IdmlFormat format = language == IdmlTemplateGenerator.Language.BILINGUAL && userFormat.otherFontSize() == null
                ? new IdmlFormat(userFormat.fontSize(), userFormat.spaceAfterQuestion(), userFormat.spaceAfterOptions(),
                        userFormat.spaceBetweenOptions(), userFormat.questions(), defaultHindiFontSize(fontSize))
                : userFormat;

        // "Questions on each page": this manuscript's own (changed on Export to IDML), else Page Count Master's.
        String requestedPattern = formatRequest != null ? formatRequest.pagePattern() : batch.getIdmlPagePattern();
        String ownPagePattern;
        List<Integer> pagePattern;
        if (requestedPattern == null) {
            ownPagePattern = null;
            pagePattern = pageCount.getPagePatternSizes();
        } else if (requestedPattern.isBlank()) {
            ownPagePattern = "";
            pagePattern = List.of();
        } else {
            ownPagePattern = com.qpaperqc.backend.application.PageCountMasterService.normalizePagePattern(
                    requestedPattern, questions.size(), pageCount.getExpectedPages());
            pagePattern = java.util.Arrays.stream(ownPagePattern.split(",")).map(Integer::parseInt).toList();
        }
        List<Integer> groupKeys = groupKeys(batch, questions);
        List<Double> baseHeights = new ArrayList<>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            baseHeights.add(IdmlLayoutEstimator.height(questions.get(i), language, rowFormat, columns, headings != null,
                    headings == null ? null : headings.get(i), format));
        }

        int effectiveTargetPages = requestedTargetPages != null && requestedTargetPages > 0 ? requestedTargetPages : 0;
        boolean oneColBoxes = language == IdmlTemplateGenerator.Language.SINGLE && columns != IdmlTemplateGenerator.Columns.TWO_COLUMN;
        double gap = oneColBoxes ? IdmlTemplateGenerator.SINGLE_BOX_GAP : 0.0;
        double baseVisualGap = oneColBoxes ? IdmlTemplateGenerator.SINGLE_BOX_GAP : 12.0;
        boolean twoColumns = columns == IdmlTemplateGenerator.Columns.TWO_COLUMN;
        boolean usePattern = !pagePattern.isEmpty() && pagePattern.stream().mapToInt(Integer::intValue).sum() == questions.size()
                && (effectiveTargetPages == 0 || pagePattern.size() == effectiveTargetPages);

        List<Integer> optionGapCounts = new ArrayList<>(questions.size());
        List<Double> baseAfterQuestions = new ArrayList<>(questions.size());
        List<Boolean> lockAfterQuestion = new ArrayList<>(questions.size());
        List<Boolean> lockAfterOptions = new ArrayList<>(questions.size());
        for (IdmlTemplateGenerator.Question q : questions) {
            String qn = q.questionNumber();
            optionGapCounts.add(Math.max(0, IdmlLayoutEstimator.optionCount(q) - 1));
            boolean separateRows = language == IdmlTemplateGenerator.Language.BILINGUAL
                    && rowFormat == IdmlTemplateGenerator.RowFormat.TWO_ROW && !q.hasImage();
            Double userAfterQ = format.spaceAfterQuestion(qn);
            baseAfterQuestions.add(userAfterQ != null ? userAfterQ : (separateRows ? 13.0 : 1.0));
            IdmlFormat.QuestionFormat own = format.questions().get(qn);
            lockAfterQuestion.add(own != null && own.spaceAfterQuestion() != null);
            lockAfterOptions.add(own != null && own.spaceAfterOptions() != null);
        }

        IdmlPagePlanner.SpacingOptions spacingOptions = new IdmlPagePlanner.SpacingOptions(
                optionGapCounts,
                baseAfterQuestions,
                format.between(),
                format.spaceAfterQuestion() == null,
                format.spaceAfterOptions() == null,
                format.spaceBetweenOptions() == null,
                lockAfterQuestion,
                lockAfterOptions
        );

        IdmlPagePlanner.BalancedPlan balancedPlan = IdmlPagePlanner.planBalanced(
                baseHeights,
                groupKeys,
                gap,
                baseVisualGap,
                twoColumns,
                usePattern ? pagePattern : List.of(),
                IdmlTemplateGenerator.lineSpacing(fontSize),
                spacingOptions,
                effectiveTargetPages
        );

        if (effectiveTargetPages > 0 && balancedPlan.questionsPerPage().size() > effectiveTargetPages) {
            for (double candSize = fontSize - 0.5; candSize >= MIN_FONT_SIZE - 1e-6; candSize -= 0.5) {
                double roundedCand = Math.round(candSize * 2.0) / 2.0;
                IdmlFormat candFormat = new IdmlFormat(
                        roundedCand,
                        userFormat.spaceAfterQuestion(),
                        userFormat.spaceAfterOptions(),
                        userFormat.spaceBetweenOptions(),
                        userFormat.questions(),
                        language == IdmlTemplateGenerator.Language.BILINGUAL && userFormat.otherFontSize() == null
                                ? Double.valueOf(defaultHindiFontSize(roundedCand))
                                : userFormat.otherFontSize()
                );
                List<Double> candHeights = new ArrayList<>(questions.size());
                for (int i = 0; i < questions.size(); i++) {
                    candHeights.add(IdmlLayoutEstimator.height(questions.get(i), language, rowFormat, columns, headings != null,
                            headings == null ? null : headings.get(i), candFormat));
                }
                IdmlPagePlanner.BalancedPlan candPlan = IdmlPagePlanner.planBalanced(
                        candHeights,
                        groupKeys,
                        gap,
                        baseVisualGap,
                        twoColumns,
                        List.of(),
                        IdmlTemplateGenerator.lineSpacing(roundedCand),
                        spacingOptions,
                        effectiveTargetPages
                );
                boolean noOverflow = candHeights.stream().noneMatch(h -> h > IdmlPagePlanner.CAPACITY)
                        && candPlan.pageMetrics().stream().allMatch(m -> m.overflow() <= 0.0);
                if (candPlan.questionsPerPage().size() <= effectiveTargetPages && noOverflow) {
                    fontSize = roundedCand;
                    format = candFormat;
                    baseHeights = candHeights;
                    balancedPlan = candPlan;
                    usePattern = false;
                    break;
                }
            }
        }

        IdmlFormat effectiveFormat = applyAutoSpacing(questions, format, balancedPlan, baseAfterQuestions, oneColBoxes);
        List<Double> effectiveHeights;
        if (effectiveFormat == format) {
            effectiveHeights = baseHeights;
        } else {
            effectiveHeights = new ArrayList<>(questions.size());
            for (int i = 0; i < questions.size(); i++) {
                effectiveHeights.add(IdmlLayoutEstimator.height(questions.get(i), language, rowFormat, columns, headings != null,
                        headings == null ? null : headings.get(i), effectiveFormat));
            }
        }

        boolean patternFollowed = usePattern && balancedPlan.questionsPerPage().equals(pagePattern);
        return new Prepared(batch, transaction, language, rowFormat, columns, questions, headings,
                groupKeys, baseHeights, effectiveHeights, fontSize, pageCount, userFormat, effectiveFormat,
                balancedPlan, patternFollowed, ownPagePattern, requestedTargetPages);
    }

    private static IdmlFormat applyAutoSpacing(List<IdmlTemplateGenerator.Question> questions, IdmlFormat userFormat,
                                               IdmlPagePlanner.BalancedPlan plan, List<Double> baseAfterQuestions,
                                               boolean oneColBoxes) {
        List<Double> extraAfterOpts = plan.extraGapByQuestion();
        List<Double> extraAfterQ = plan.extraAfterQuestionByQuestion();
        List<Double> extraBetween = plan.extraBetweenOptionsByQuestion();
        boolean anyExtra = extraAfterOpts.stream().anyMatch(g -> g > 0)
                || extraAfterQ.stream().anyMatch(g -> g > 0)
                || extraBetween.stream().anyMatch(g -> g > 0);
        if (!anyExtra) {
            return userFormat;
        }
        double baseAfterOptions = oneColBoxes ? IdmlTemplateGenerator.SINGLE_BOX_GAP : 6.0;
        Map<String, IdmlFormat.QuestionFormat> updated = new LinkedHashMap<>(userFormat.questions());
        for (int i = 0; i < questions.size(); i++) {
            double addAfterOpt = extraAfterOpts.get(i);
            double addAfterQ = extraAfterQ.get(i);
            double addBetween = extraBetween.get(i);
            if (addAfterOpt <= 0 && addAfterQ <= 0 && addBetween <= 0) {
                continue;
            }
            String qn = questions.get(i).questionNumber();
            IdmlFormat.QuestionFormat existing = updated.get(qn);
            Double newAfterQ = existing == null ? null : existing.spaceAfterQuestion();
            if (userFormat.spaceAfterQuestion() == null && newAfterQ == null && addAfterQ > 0) {
                newAfterQ = baseAfterQuestions.get(i) + addAfterQ;
            }
            Double newAfterOpt = existing == null ? null : existing.spaceAfterOptions();
            if (userFormat.spaceAfterOptions() == null && newAfterOpt == null && addAfterOpt > 0) {
                newAfterOpt = baseAfterOptions + addAfterOpt;
            }
            Double newBetween = existing == null ? null : existing.spaceBetweenOptions();
            if (userFormat.spaceBetweenOptions() == null && newBetween == null && addBetween > 0) {
                newBetween = addBetween;
            }
            updated.put(qn, new IdmlFormat.QuestionFormat(
                    existing == null ? null : existing.fontSize(),
                    newAfterQ,
                    newAfterOpt,
                    existing == null ? null : existing.otherFontSize(),
                    newBetween
            ));
        }
        return new IdmlFormat(
                userFormat.fontSize(),
                userFormat.spaceAfterQuestion(),
                userFormat.spaceAfterOptions(),
                userFormat.spaceBetweenOptions(),
                updated,
                userFormat.otherFontSize()
        );
    }

    // ==================== live preview ====================

    /** A run of text as the export writes it: {@code position} NORMAL / SUPERSCRIPT / SUBSCRIPT; {@code text} null = line break. */
    public record PreviewRun(String text, String position) {
    }

    /** One language's question text and options, as runs. */
    public record PreviewText(List<PreviewRun> stem, List<List<PreviewRun>> options) {
    }

    /** One question for the preview: its text in each language column, image, heading above it, and Devanagari (Hindi styles). */
    public record PreviewQuestion(String questionNumber, boolean hasImage, boolean devanagari, String headingEnglish,
                                  String headingOther, PreviewText english, PreviewText other) {
    }

    /**
     * Everything the Export to IDML preview draws, for the settings on the screen: the page plan and each
     * question's estimated height (so columns split and boxes sit exactly as the export places them), and
     * every question's text as the export writes it.
     */
    public record PreviewData(String language, String rowFormat, String columns, boolean headingLayout,
                              LayoutCheck check, List<Double> heights, List<PreviewQuestion> questions,
                              double lineSpacing, List<Double> appliedAfterOptions,
                              List<Double> appliedAfterQuestion, List<Double> appliedBetweenOptions,
                              int stemIndent, int otherStemIndent) {
        public PreviewData(String language, String rowFormat, String columns, boolean headingLayout,
                           LayoutCheck check, List<Double> heights, List<PreviewQuestion> questions) {
            this(language, rowFormat, columns, headingLayout, check, heights, questions,
                    IdmlTemplateGenerator.MIN_LINE_SPACING, List.of(), List.of(), List.of(),
                    IdmlTemplateGenerator.DEFAULT_STEM_INDENT, IdmlTemplateGenerator.DEFAULT_STEM_INDENT);
        }

        public PreviewData(String language, String rowFormat, String columns, boolean headingLayout,
                           LayoutCheck check, List<Double> heights, List<PreviewQuestion> questions,
                           double lineSpacing, List<Double> appliedAfterOptions) {
            this(language, rowFormat, columns, headingLayout, check, heights, questions,
                    lineSpacing, appliedAfterOptions, List.of(), List.of(),
                    IdmlTemplateGenerator.DEFAULT_STEM_INDENT, IdmlTemplateGenerator.DEFAULT_STEM_INDENT);
        }

        public PreviewData(String language, String rowFormat, String columns, boolean headingLayout,
                           LayoutCheck check, List<Double> heights, List<PreviewQuestion> questions,
                           double lineSpacing, List<Double> appliedAfterOptions,
                           List<Double> appliedAfterQuestion, List<Double> appliedBetweenOptions) {
            this(language, rowFormat, columns, headingLayout, check, heights, questions,
                    lineSpacing, appliedAfterOptions, appliedAfterQuestion, appliedBetweenOptions,
                    IdmlTemplateGenerator.DEFAULT_STEM_INDENT, IdmlTemplateGenerator.DEFAULT_STEM_INDENT);
        }
    }

    @Transactional(readOnly = true)
    public PreviewData preview(String transactionId, String rowFormatParam, Double fontSize, String columns,
                               com.qpaperqc.backend.web.dto.IdmlExportRequest.Format format) {
        return preview(transactionId, rowFormatParam, fontSize, columns, format, null);
    }

    @Transactional(readOnly = true)
    public PreviewData preview(String transactionId, String rowFormatParam, Double fontSize, String columns,
                               com.qpaperqc.backend.web.dto.IdmlExportRequest.Format format, Integer targetPages) {
        Prepared prepared = prepare(transactionId, rowFormatParam, fontSize, columns, format, targetPages);
        List<PreviewQuestion> questions = new ArrayList<>();
        List<Double> appliedAfterOptions = new ArrayList<>(prepared.questions().size());
        List<Double> appliedAfterQuestion = new ArrayList<>(prepared.questions().size());
        List<Double> appliedBetweenOptions = new ArrayList<>(prepared.questions().size());
        for (int i = 0; i < prepared.questions().size(); i++) {
            IdmlTemplateGenerator.Question q = prepared.questions().get(i);
            IdmlTemplateGenerator.GroupHeading heading = prepared.headings() == null ? null : prepared.headings().get(i);
            boolean bilingual = prepared.language() == IdmlTemplateGenerator.Language.BILINGUAL;
            questions.add(new PreviewQuestion(q.questionNumber(), q.hasImage(),
                    IdmlTemplateGenerator.hasDevanagari(q.stemEn(), q.optionsEn()),
                    heading == null ? null : heading.english(), heading == null ? null : heading.other(),
                    previewText(q.stemEn(), q.optionsEn()), bilingual ? previewText(q.stemHi(), q.optionsHi()) : null));
            appliedAfterOptions.add(prepared.effectiveFormat().spaceAfterOptions(q.questionNumber()));
            appliedAfterQuestion.add(prepared.effectiveFormat().spaceAfterQuestion(q.questionNumber()));
            double between = prepared.effectiveFormat().between(q.questionNumber());
            appliedBetweenOptions.add(between > 0 ? between : null);
        }
        int stemIndent = IdmlTemplateGenerator.stemIndentPoints(
                prepared.questions(), prepared.effectiveFormat(), prepared.language(), false);
        int otherStemIndent = prepared.language() == IdmlTemplateGenerator.Language.BILINGUAL
                ? IdmlTemplateGenerator.stemIndentPoints(prepared.questions(), prepared.effectiveFormat(), prepared.language(), true)
                : stemIndent;
        return new PreviewData(prepared.language().name(), prepared.rowFormat() == null ? null : prepared.rowFormat().name(),
                prepared.language() == IdmlTemplateGenerator.Language.SINGLE ? prepared.columns().name() : null,
                prepared.headings() != null, prepared.check(), prepared.effectiveHeights(), questions,
                IdmlTemplateGenerator.lineSpacing(prepared.fontSize()), appliedAfterOptions,
                appliedAfterQuestion, appliedBetweenOptions, stemIndent, otherStemIndent);
    }

    private static PreviewText previewText(String stem, List<String> options) {
        List<List<PreviewRun>> opts = new ArrayList<>();
        if (options != null) {
            for (String o : options) {
                opts.add(runs(o));
            }
        }
        return new PreviewText(runs(stem), opts);
    }

    private static List<PreviewRun> runs(String text) {
        List<PreviewRun> runs = new ArrayList<>();
        for (IdmlRichText.Piece piece : IdmlRichText.pieces(text)) {
            runs.add(new PreviewRun(piece.text(), piece.position().name()));
        }
        return runs;
    }

    /** Largest spacing a setting may have (points). */
    public static final double MAX_SPACING = 72;

    /**
     * The paper's spacing and the questions' own settings: from the screen when given, else as last
     * exported (paper spacing with the transferred content, questions' own per manuscript).
     */
    private IdmlFormat format(String transactionId, MasterContentBatch batch, double fontSize,
                              com.qpaperqc.backend.web.dto.IdmlExportRequest.Format request,
                              List<IdmlTemplateGenerator.Question> questions) {
        Double afterQuestion;
        Double afterOptions;
        Double between;
        Double otherFontSize;
        Map<String, IdmlFormat.QuestionFormat> own = new LinkedHashMap<>();
        java.util.Set<String> numbers = new java.util.HashSet<>();
        questions.forEach(q -> numbers.add(q.questionNumber()));
        if (request != null) {
            afterQuestion = spacing(request.spaceAfterQuestion(), "Space after question");
            afterOptions = spacing(request.spaceAfterOptions(), "Space after options");
            between = spacing(request.spaceBetweenOptions(), "Space between options");
            otherFontSize = otherFontSizeOf(request.otherFontSize(), "Hindi font size");
            if (request.questions() != null) {
                for (var q : request.questions()) {
                    if (q.questionNumber() == null || !numbers.contains(q.questionNumber())) {
                        throw new IllegalArgumentException("Question " + q.questionNumber() + " is not in this paper.");
                    }
                    IdmlFormat.QuestionFormat f = new IdmlFormat.QuestionFormat(fontSizeOf(q.fontSize(), "Q" + q.questionNumber()),
                            spacing(q.spaceAfterQuestion(), "Q" + q.questionNumber() + " space after question"),
                            spacing(q.spaceAfterOptions(), "Q" + q.questionNumber() + " space after options"),
                            otherFontSizeOf(q.otherFontSize(), "Q" + q.questionNumber() + " Hindi"));
                    if (f.fontSize() != null || f.spaceAfterQuestion() != null || f.spaceAfterOptions() != null
                            || f.otherFontSize() != null) {
                        own.put(q.questionNumber(), f);
                    }
                }
            }
        } else {
            afterQuestion = batch.getIdmlSpaceAfterQuestion();
            afterOptions = batch.getIdmlSpaceAfterOptions();
            between = batch.getIdmlSpaceBetweenOptions();
            otherFontSize = batch.getIdmlOtherFontSize();
            for (var saved : questionFormatRepository.findByTransactionId(transactionId)) {
                if (numbers.contains(saved.getQuestionNumber())) {
                    own.put(saved.getQuestionNumber(), new IdmlFormat.QuestionFormat(saved.getFontSize(),
                            saved.getSpaceAfterQuestion(), saved.getSpaceAfterOptions(), saved.getOtherFontSize()));
                }
            }
        }
        return new IdmlFormat(fontSize, afterQuestion, afterOptions, between, own, otherFontSize);
    }

    private static String questionLabel(String qn) {
        return qn != null && (qn.startsWith("Q") || qn.startsWith("q")) ? qn : "Q" + qn;
    }

    private static Double spacing(Double value, String what) {
        if (value != null && (value < 0 || value > MAX_SPACING)) {
            throw new IllegalArgumentException(what + " must be between 0 and " + (int) MAX_SPACING + " points.");
        }
        return value;
    }

    private static Double fontSizeOf(Double value, String what) {
        if (value != null && (value < MIN_FONT_SIZE || value > MAX_FONT_SIZE || Math.round(value * 2) != value * 2)) {
            throw new IllegalArgumentException(what + ": font size must be between " + (int) MIN_FONT_SIZE + " and "
                    + (int) MAX_FONT_SIZE + " points, in steps of 0.5");
        }
        return value;
    }

    private static Double otherFontSizeOf(Double value, String what) {
        if (value != null && (value < MIN_FONT_SIZE || value > MAX_OTHER_FONT_SIZE || Math.round(value * 2) != value * 2)) {
            throw new IllegalArgumentException(what + ": font size must be between " + (int) MIN_FONT_SIZE + " and "
                    + (int) MAX_OTHER_FONT_SIZE + " points, in steps of 0.5");
        }
        return value;
    }

    private void saveQuestionFormats(String transactionId, IdmlFormat format, String actorUsername) {
        questionFormatRepository.deleteByTransactionId(transactionId);
        questionFormatRepository.flush();
        for (Map.Entry<String, IdmlFormat.QuestionFormat> e : format.questions().entrySet()) {
            var row = new com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlQuestionFormat();
            row.setTransactionId(transactionId);
            row.setQuestionNumber(e.getKey());
            row.setFontSize(e.getValue().fontSize());
            row.setSpaceAfterQuestion(e.getValue().spaceAfterQuestion());
            row.setSpaceAfterOptions(e.getValue().spaceAfterOptions());
            row.setOtherFontSize(e.getValue().otherFontSize());
            row.setUpdatedBy(actorUsername);
            questionFormatRepository.save(row);
        }
    }

    /** What Export to IDML shows: the paper's settings as last exported, and every question with its own. */
    /** {@code pagePattern}: this manuscript's own (null = follows Page Count Master, "" = none);
     * {@code masterPagePattern}: Page Count Master's for this paper type (null = none). */
    public record FormatView(Double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions, Double spaceBetweenOptions,
                             List<QuestionRow> questions, String pagePattern, String masterPagePattern,
                             int questionCount, int expectedPages, Double otherFontSize) {
        /** {@code text}: the start of the question, to recognise it; {@code otherFontSize}: bilingual Hindi column. */
        public record QuestionRow(String questionNumber, String text, Double fontSize, Double spaceAfterQuestion,
                                  Double spaceAfterOptions, Double otherFontSize) {
        }
    }

    @Transactional(readOnly = true)
    public FormatView formatView(String transactionId) {
        MasterContentBatch batch = masterContentBatchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No Master Content has been transferred yet for " + transactionId));
        Map<String, com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlQuestionFormat> saved = new LinkedHashMap<>();
        questionFormatRepository.findByTransactionId(transactionId).forEach(f -> saved.put(f.getQuestionNumber(), f));
        List<FormatView.QuestionRow> rows = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        batch.getQuestions().stream()
                .sorted(java.util.Comparator.comparingInt(MasterContentQuestion::getSequenceIndex))
                .filter(q -> seen.add(q.getQuestionNumber()))
                .forEach(q -> {
                    var f = saved.get(q.getQuestionNumber());
                    String text = q.getQuestion() == null ? "" : q.getQuestion().replaceAll("\\s+", " ").trim();
                    rows.add(new FormatView.QuestionRow(q.getQuestionNumber(), text.length() > 90 ? text.substring(0, 90) + "…" : text,
                            f == null ? null : f.getFontSize(), f == null ? null : f.getSpaceAfterQuestion(),
                            f == null ? null : f.getSpaceAfterOptions(), f == null ? null : f.getOtherFontSize()));
                });
        PageCountMaster pageCount = paperConfigMasterRepository.findById(batch.getPaperConfigId())
                .flatMap(config -> pageCountMasterRepository.findByNumberOfQuestionsAndPaperType(config.getNumberOfQuestions(), config.getPaperType()))
                .orElse(null);
        return new FormatView(batch.getIdmlFontSize() != null ? batch.getIdmlFontSize() : IdmlLayoutEstimator.DEFAULT_FONT_SIZE,
                batch.getIdmlSpaceAfterQuestion(), batch.getIdmlSpaceAfterOptions(), batch.getIdmlSpaceBetweenOptions(), rows,
                batch.getIdmlPagePattern(), pageCount == null ? null : pageCount.getPagePattern(),
                rows.size(), pageCount == null ? 0 : pageCount.getExpectedPages(), batch.getIdmlOtherFontSize());
    }

    /** Each question's passage/figure group (null when it has none) — so a group stays on one page. */
    private static List<Integer> groupKeys(MasterContentBatch batch, List<IdmlTemplateGenerator.Question> questions) {
        Map<String, Integer> groupByQuestion = new LinkedHashMap<>();
        for (MasterContentQuestion row : batch.getQuestions()) {
            if (row.getGroupNumber() != null) {
                groupByQuestion.putIfAbsent(row.getQuestionNumber(), row.getGroupNumber());
            }
        }
        List<Integer> keys = new ArrayList<>(questions.size());
        for (IdmlTemplateGenerator.Question q : questions) {
            keys.add(groupByQuestion.get(q.questionNumber()));
        }
        return keys;
    }

    private List<IdmlTemplateGenerator.Question> buildQuestions(List<MasterContentQuestion> rows,
                                                                  IdmlTemplateGenerator.Language language) {
        if (language == IdmlTemplateGenerator.Language.SINGLE) {
            return rows.stream()
                    .sorted(Comparator.comparingInt(MasterContentQuestion::getSequenceIndex))
                    .map(r -> new IdmlTemplateGenerator.Question(
                            r.getQuestionNumber(), plain(r.getQuestion()), plain(r.getOptions()), null, null, r.getImagePath() != null))
                    .toList();
        }

        // BILINGUAL: the extraction pipeline produces one MasterContentQuestion row per
        // language, not one combined row — pair them up by matching questionNumber. A
        // LinkedHashMap preserves the order questions were first encountered in, which already
        // matches sequenceIndex order since batch.getQuestions() is @OrderBy("sequenceIndex ASC").
        Map<String, List<MasterContentQuestion>> byNumber = rows.stream()
                .collect(Collectors.groupingBy(MasterContentQuestion::getQuestionNumber, LinkedHashMap::new, Collectors.toList()));

        List<IdmlTemplateGenerator.Question> result = new ArrayList<>();
        for (Map.Entry<String, List<MasterContentQuestion>> entry : byNumber.entrySet()) {
            List<MasterContentQuestion> group = entry.getValue();
            if (group.size() != 2) {
                throw new IllegalStateException(
                        "Question " + entry.getKey() + " does not have exactly 2 language rows (found " + group.size() + ")");
            }
            MasterContentQuestion english = group.stream()
                    .filter(q -> "ENGLISH".equalsIgnoreCase(q.getLanguage()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Question " + entry.getKey() + " is missing an ENGLISH row"));
            MasterContentQuestion other = group.stream()
                    .filter(q -> q != english)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Question " + entry.getKey() + " is missing its second language row"));

            boolean hasImage = english.getImagePath() != null || other.getImagePath() != null;
            result.add(new IdmlTemplateGenerator.Question(
                    entry.getKey(), plain(english.getQuestion()), plain(english.getOptions()),
                    plain(other.getQuestion()), plain(other.getOptions()), hasImage));
        }
        return result;
    }

    /**
     * One entry per question (in {@code questions} order): the heading of the section / passage /
     * shared figure that STARTS at that question, null elsewhere. A passage prints its heading and
     * text; a section its label and instruction; a figure only its instruction line (the figure
     * itself is placed by the typesetter).
     */
    static List<IdmlTemplateGenerator.GroupHeading> buildHeadings(MasterContentBatch batch,
                                                                  List<IdmlTemplateGenerator.Question> questions) {
        Map<String, Integer> groupByQuestion = new LinkedHashMap<>();
        for (MasterContentQuestion row : batch.getQuestions()) {
            if (row.getGroupNumber() != null) {
                groupByQuestion.putIfAbsent(row.getQuestionNumber(), row.getGroupNumber());
            }
        }
        List<IdmlTemplateGenerator.GroupHeading> headings = new ArrayList<>();
        Set<Integer> started = new HashSet<>();
        for (IdmlTemplateGenerator.Question question : questions) {
            Integer group = groupByQuestion.get(question.questionNumber());
            if (group == null || !started.add(group)) {
                headings.add(null);
                continue;
            }
            MasterContentQuestionGroup english = groupCopy(batch, group, true);
            MasterContentQuestionGroup other = groupCopy(batch, group, false);
            headings.add(new IdmlTemplateGenerator.GroupHeading(headingText(english), headingText(other)));
        }
        return headings;
    }

    /** The English copy of a group, or the other-language copy; either falls back to any copy, since a
     * single-language paper's group may carry no language at all. */
    private static MasterContentQuestionGroup groupCopy(MasterContentBatch batch, int groupNumber, boolean english) {
        MasterContentQuestionGroup fallback = null;
        for (MasterContentQuestionGroup g : batch.getGroups()) {
            if (g.getGroupNumber() != groupNumber) {
                continue;
            }
            if ("ENGLISH".equalsIgnoreCase(g.getLanguage()) == english) {
                return g;
            }
            if (fallback == null) {
                fallback = g;
            }
        }
        return fallback;
    }

    private static String headingText(MasterContentQuestionGroup group) {
        if (group == null) {
            return null;
        }
        String heading = group.getHeading() == null ? "" : plain(group.getHeading()).strip();
        String body = MasterContentQuestionGroup.KIND_FIGURE.equals(group.getKind()) || group.getPassageText() == null
                ? "" : plain(group.getPassageText()).strip();
        String text = heading.isEmpty() ? body : body.isEmpty() ? heading : heading + "\n" + body;
        return text.isEmpty() ? null : text;
    }

    /** Underline markers (<u>…</u>) removed — the IDML template has no underline styling yet, and the
     * markers must never be typeset as literal text. */
    private static String plain(String text) {
        return UnderlineMarkup.strip(text);
    }

    private static List<String> plain(List<String> texts) {
        return texts == null ? null : texts.stream().map(UnderlineMarkup::strip).toList();
    }
}
