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

    public IdmlExportService(MasterContentBatchRepository masterContentBatchRepository,
                              PaperConfigMasterRepository paperConfigMasterRepository,
                              PageCountMasterRepository pageCountMasterRepository,
                              ManuscriptProcessingTransactionRepository manuscriptProcessingTransactionRepository,
                              IdmlTemplateGenerator generator,
                              com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlQuestionFormatRepository questionFormatRepository) {
        this.questionFormatRepository = questionFormatRepository;
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.pageCountMasterRepository = pageCountMasterRepository;
        this.manuscriptProcessingTransactionRepository = manuscriptProcessingTransactionRepository;
        this.generator = generator;
    }

    /** Font sizes the Export to IDML screen may choose (points); 12 is the template's own size. */
    public static final double MIN_FONT_SIZE = 8;
    public static final double MAX_FONT_SIZE = 18;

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
        return prepare(transactionId, rowFormatParam, fontSize, columns, format).check();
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
        Prepared prepared = prepare(transactionId, rowFormatParam, fontSize, columns, formatRequest);
        LayoutCheck check = prepared.check();
        if (!check.tooTallQuestions().isEmpty()) {
            throw new IllegalArgumentException(check.tooTallQuestions().stream().map(q -> "Q" + q)
                    .collect(Collectors.joining(", ")) + " would not fit on one page at " + IdmlTemplateGenerator.formatPoints(check.fontSize())
                    + " pt — a question and its options must stay on one page. Choose a smaller font size.");
        }
        prepared.batch().setIdmlFontSize(prepared.fontSize() == IdmlLayoutEstimator.DEFAULT_FONT_SIZE ? null : prepared.fontSize());
        if (prepared.language() == IdmlTemplateGenerator.Language.SINGLE) {
            prepared.batch().setIdmlColumns(prepared.columns() == IdmlTemplateGenerator.Columns.TWO_COLUMN
                    ? prepared.columns().name() : null);
        }
        IdmlFormat format = prepared.format();
        prepared.batch().setIdmlSpaceAfterQuestion(format.spaceAfterQuestion());
        prepared.batch().setIdmlSpaceAfterOptions(format.spaceAfterOptions());
        prepared.batch().setIdmlSpaceBetweenOptions(format.spaceBetweenOptions());
        prepared.batch().setIdmlPagePattern(prepared.ownPagePattern());
        prepared.batch().setIdmlOtherFontSize(format.otherFontSize());
        masterContentBatchRepository.save(prepared.batch());
        saveQuestionFormats(transactionId, format, actorUsername);
        try {
            return generator.generate(prepared.questions(), prepared.language(), prepared.rowFormat(), prepared.columns(),
                    check.questionsPerPage(), check.roughWorkPages(), transactionId,
                    prepared.transaction().getOriginalFileName(), prepared.headings(), prepared.format(),
                    prepared.language() == IdmlTemplateGenerator.Language.SINGLE ? prepared.heights() : null,
                    prepared.groupKeys());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public byte[] export(String transactionId, String rowFormatParam) {
        return export(transactionId, rowFormatParam, null);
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
                              List<String> tooTallQuestions, String columns, boolean pagePattern, List<Integer> overfullPages) {
        public LayoutCheck(double fontSize, int questionCount, List<Integer> questionsPerPage, int contentPages,
                           int roughWorkPages, int expectedPages, int targetQuestionsPerPage, int pagesOver,
                           List<String> tooTallQuestions, String columns) {
            this(fontSize, questionCount, questionsPerPage, contentPages, roughWorkPages, expectedPages, targetQuestionsPerPage,
                    pagesOver, tooTallQuestions, columns, false, List.of());
        }
    }

    private record Prepared(MasterContentBatch batch, ManuscriptProcessingTransaction transaction,
                            IdmlTemplateGenerator.Language language, IdmlTemplateGenerator.RowFormat rowFormat,
                            IdmlTemplateGenerator.Columns columns, List<IdmlTemplateGenerator.Question> questions, List<IdmlTemplateGenerator.GroupHeading> headings,
                            List<Integer> groupKeys, List<Double> heights, double fontSize, PageCountMaster pageCount,
                            IdmlFormat format, List<Integer> pagePattern, String ownPagePattern) {

        LayoutCheck check() {
            // Separate question boxes are kept apart by a gap; table rows (bilingual, and single-language
            // two columns) sit directly on each other — the cells' padding keeps questions apart.
            double gap = language == IdmlTemplateGenerator.Language.SINGLE && columns != IdmlTemplateGenerator.Columns.TWO_COLUMN
                    ? IdmlTemplateGenerator.SINGLE_BOX_GAP : 0;
            // Page Count Master's "questions on each page", when set, is the target: the pages are laid out
            // exactly so; otherwise they are filled by height.
            List<Integer> pattern = pagePattern;
            boolean usePattern = !pattern.isEmpty() && pattern.stream().mapToInt(Integer::intValue).sum() == questions.size();
            List<Integer> pages = usePattern ? pattern
                    : columns == IdmlTemplateGenerator.Columns.TWO_COLUMN
                    ? IdmlPagePlanner.planTwoColumns(heights, groupKeys, gap)
                    : IdmlPagePlanner.plan(heights, groupKeys, gap);
            // Pages whose questions look too tall for them at this size (only possible with a fixed pattern).
            List<Integer> overfull = new ArrayList<>();
            if (usePattern) {
                int from = 0;
                for (int p = 0; p < pages.size(); p++) {
                    List<Double> pageHeights = heights.subList(from, from + pages.get(p));
                    boolean fits = columns == IdmlTemplateGenerator.Columns.TWO_COLUMN
                            ? IdmlPagePlanner.fitsTwoColumns(pageHeights, gap)
                            : pageHeights.stream().mapToDouble(Double::doubleValue).sum() + gap * (pageHeights.size() - 1)
                                    <= IdmlPagePlanner.CAPACITY;
                    if (!fits) {
                        overfull.add(p + 1);
                    }
                    from += pages.get(p);
                }
            }
            int expected = pageCount.getExpectedPages();
            List<String> tooTall = new ArrayList<>();
            for (int i = 0; i < questions.size(); i++) {
                if (heights.get(i) > IdmlPagePlanner.CAPACITY) {
                    tooTall.add(questions.get(i).questionNumber());
                }
            }
            return new LayoutCheck(fontSize, questions.size(), pages, pages.size(), Math.max(0, expected - pages.size()),
                    expected, pageCount.getQuestionsPerPage(), Math.max(0, pages.size() - expected), tooTall,
                    language == IdmlTemplateGenerator.Language.SINGLE ? columns.name() : null, usePattern, overfull);
        }
    }

    private Prepared prepare(String transactionId, String rowFormatParam, Double requestedFontSize, String columnsParam,
                             com.qpaperqc.backend.web.dto.IdmlExportRequest.Format formatRequest) {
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
                throw new IllegalArgumentException("rowFormat is required for Bilingual papers (ONE_ROW or TWO_ROW)");
            }
            try {
                rowFormat = IdmlTemplateGenerator.RowFormat.valueOf(rowFormatParam);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Unsupported rowFormat: " + rowFormatParam);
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

        IdmlTemplateGenerator.Columns columns = IdmlTemplateGenerator.Columns.ONE_COLUMN;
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

        IdmlFormat format = format(transactionId, batch, fontSize, formatRequest, questions);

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
        List<Double> heights = new ArrayList<>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            heights.add(IdmlLayoutEstimator.height(questions.get(i), language, rowFormat, columns, headings != null,
                    headings == null ? null : headings.get(i), format));
        }

        return new Prepared(batch, transaction, language, rowFormat, columns, questions, headings,
                groupKeys(batch, questions), heights, fontSize, pageCount, format, pagePattern, ownPagePattern);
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
                              LayoutCheck check, List<Double> heights, List<PreviewQuestion> questions) {
    }

    @Transactional(readOnly = true)
    public PreviewData preview(String transactionId, String rowFormatParam, Double fontSize, String columns,
                               com.qpaperqc.backend.web.dto.IdmlExportRequest.Format format) {
        Prepared prepared = prepare(transactionId, rowFormatParam, fontSize, columns, format);
        List<PreviewQuestion> questions = new ArrayList<>();
        for (int i = 0; i < prepared.questions().size(); i++) {
            IdmlTemplateGenerator.Question q = prepared.questions().get(i);
            IdmlTemplateGenerator.GroupHeading heading = prepared.headings() == null ? null : prepared.headings().get(i);
            boolean bilingual = prepared.language() == IdmlTemplateGenerator.Language.BILINGUAL;
            questions.add(new PreviewQuestion(q.questionNumber(), q.hasImage(),
                    IdmlTemplateGenerator.hasDevanagari(q.stemEn(), q.optionsEn()),
                    heading == null ? null : heading.english(), heading == null ? null : heading.other(),
                    previewText(q.stemEn(), q.optionsEn()), bilingual ? previewText(q.stemHi(), q.optionsHi()) : null));
        }
        return new PreviewData(prepared.language().name(), prepared.rowFormat() == null ? null : prepared.rowFormat().name(),
                prepared.language() == IdmlTemplateGenerator.Language.SINGLE ? prepared.columns().name() : null,
                prepared.headings() != null, prepared.check(), prepared.heights(), questions);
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
            otherFontSize = fontSizeOf(request.otherFontSize(), "Hindi font size");
            if (request.questions() != null) {
                for (var q : request.questions()) {
                    if (q.questionNumber() == null || !numbers.contains(q.questionNumber())) {
                        throw new IllegalArgumentException("Question " + q.questionNumber() + " is not in this paper.");
                    }
                    IdmlFormat.QuestionFormat f = new IdmlFormat.QuestionFormat(fontSizeOf(q.fontSize(), "Q" + q.questionNumber()),
                            spacing(q.spaceAfterQuestion(), "Q" + q.questionNumber() + " space after question"),
                            spacing(q.spaceAfterOptions(), "Q" + q.questionNumber() + " space after options"),
                            fontSizeOf(q.otherFontSize(), "Q" + q.questionNumber() + " Hindi"));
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
