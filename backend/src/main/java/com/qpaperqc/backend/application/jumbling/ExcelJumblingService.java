package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.application.idml.JumblingIdmlAssemblyService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlImportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.web.dto.JumblingCopyResponse;
import com.qpaperqc.backend.web.dto.JumblingResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Jumbling Logic 4 — "As Per Excel". The user uploads a jumble chart: a "Question Number" column
 * (the paper's own numbers) and one column per set ("Set A", "Set B"…), where the cell is the NEW
 * number that question takes in that set — e.g. row 1, Set B = 51 means the master's Q1 becomes
 * Q51 in Set B. Nothing is random; every copy is exactly what the sheet says.
 *
 * <p>Questions may land on any page. Each set uses exactly as many content pages as the original, with page
 * breaks chosen from the questions' real heights (see {@link #planPages}). Each question moves whole, never split; a set that
 * can't fit on that many pages is refused (the export checks each page's height again). A set whose column
 * is the identity (Set A, the original) is skipped — it is the master. The sheet decides for every
 * content page, the last one included (rough-work pages are not part of the model, so never move).
 */
@Service
public class ExcelJumblingService {

    public static final String LOGIC_TYPE = "AS_PER_EXCEL";

    private static final Pattern SET_HEADER = Pattern.compile("(?i)^set\\s*([a-z0-9]+)$");
    private static final int MAX_ERRORS_SHOWN = 8;

    private final JumblingContextResolver contextResolver;
    private final JumblingRunRepository jumblingRunRepository;
    private final IdmlImportBatchRepository idmlImportBatchRepository;
    private final JumblingIdmlAssemblyService assemblyService;
    private final FileStorageService fileStorageService;

    public ExcelJumblingService(JumblingContextResolver contextResolver, JumblingRunRepository jumblingRunRepository,
                                IdmlImportBatchRepository idmlImportBatchRepository,
                                JumblingIdmlAssemblyService assemblyService, FileStorageService fileStorageService) {
        this.contextResolver = contextResolver;
        this.jumblingRunRepository = jumblingRunRepository;
        this.idmlImportBatchRepository = idmlImportBatchRepository;
        this.assemblyService = assemblyService;
        this.fileStorageService = fileStorageService;
    }

    /** One set column of the sheet: its label ("B") and, per master question number, its new position. */
    record SheetSet(String label, Map<String, Integer> newPositionByQuestion) {
    }

    @Transactional
    public JumblingResponse generate(String transactionId, byte[] excelBytes, String actorUsername) {
        return generate(transactionId, excelBytes, List.of(), actorUsername);
    }

    /**
     * {@code optionPositions} (e.g. B,C — may be empty): the option order for the questions that land on
     * page 1 of each set, chained set after set like the other option logic (Set B gets the typed order,
     * the next set applies it again to Set B's, …). Questions elsewhere keep A, B, C, D; a question with a
     * pinned option ("All of the above"…) keeps its options as they are.
     */
    @Transactional
    public JumblingResponse generate(String transactionId, byte[] excelBytes, List<String> optionPositions,
                                     String actorUsername) {
        JumblingContextResolver.Context ctx = contextResolver.resolveForGenerate(transactionId);

        List<SheetSet> sets = parseSheet(excelBytes, ctx);

        // Pages are re-filled by the questions' real heights, read from the corrected IDML.
        IdmlImportBatch importBatch = idmlImportBatchRepository.findTopByTransactionIdOrderByImportedAtDesc(transactionId)
                .orElseThrow(() -> new java.util.NoSuchElementException(
                        "No corrected IDML has been imported yet for " + transactionId));
        JumblingIdmlAssemblyService.Measure measure = assemblyService.measure(
                fileStorageService.read(importBatch.getStoragePath()), importBatch.getFrontCoverPageCount(), ctx.contentPages());
        if (measure.hasGroupHeadings()) {
            throw new IllegalArgumentException("This paper has section/group headings, which \"As Per Excel\" can't place yet.");
        }

        List<String> masterOrder = ctx.questionSlices().stream().flatMap(List::stream).toList();
        List<String> skipped = new ArrayList<>();
        List<String> usedLabels = new ArrayList<>();
        List<List<Integer>> pageOrders = new ArrayList<>();
        List<List<Integer>> pageSizes = new ArrayList<>();
        List<Double> tightSpacings = new ArrayList<>();
        List<List<String>> questionOrders = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (SheetSet set : sets) {
            List<String> newOrder = newOrder(set, masterOrder);
            if (newOrder.equals(masterOrder)) {
                skipped.add(set.label());
                continue;
            }
            Plan plan = planPages(set.label(), newOrder, measure, ctx.contentPages(), errors);
            usedLabels.add(set.label());
            pageOrders.add(identityPages(ctx));
            pageSizes.add(plan.sizes());
            tightSpacings.add(plan.tightSpacing());
            questionOrders.add(newOrder);
        }
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(joinErrors(errors));
        }
        if (usedLabels.isEmpty()) {
            throw new IllegalArgumentException("Every set in the sheet keeps the original order"
                    + (skipped.isEmpty() ? "" : " (" + String.join(", ", skipped) + ")") + " — nothing to jumble.");
        }

        List<List<String>> optionOrders = optionPositions.isEmpty() ? null : PageReorderAlgorithm.generateOrders(
                optionPositions, ctx.maxOptionLabels(), usedLabels.size(), "option", "option(s) on this question");
        java.util.Set<String> keptInPlace = new java.util.LinkedHashSet<>();

        JumblingRun run = new JumblingRun();
        run.setTransactionId(transactionId);
        run.setLogicType(LOGIC_TYPE);
        run.setPositionSequence(String.join(",", usedLabels));
        if (optionOrders != null) {
            run.setOptionPositionSequence(String.join(",", optionPositions));
        }
        run.setCopyCount(usedLabels.size());
        run.setGeneratedBy(actorUsername);

        List<JumblingCopyResponse> copyResponses = new ArrayList<>();
        for (int m = 0; m < usedLabels.size(); m++) {
            JumblingRunCopy copy = new JumblingRunCopy();
            copy.setCopyIndex(m + 1);
            copy.setPageOrder(pageOrders.get(m));
            copy.setQuestionOrder(questionOrders.get(m));
            copy.setPageSizes(pageSizes.get(m));
            copy.setTightSpacing(tightSpacings.get(m));
            Map<String, List<String>> optionOrderByQuestion = null;
            if (optionOrders != null) {
                optionOrderByQuestion = firstPageOptionOrders(questionOrders.get(m), pageSizes.get(m).get(0),
                        optionOrders.get(m), ctx, keptInPlace);
                List<String> entries = new ArrayList<>();
                for (String q : questionOrders.get(m)) {
                    entries.add(String.join(",", optionOrderByQuestion.get(q)));
                }
                copy.setOptionOrder(entries);
            }
            run.addCopy(copy);
            copyResponses.add(new JumblingCopyResponse(m + 1, pageOrders.get(m),
                    JumblingMappingBuilder.build(questionOrders.get(m), pageOrders.get(m), pageSizes.get(m), ctx,
                            optionOrderByQuestion),
                    tightSpacings.get(m)));
        }
        jumblingRunRepository.saveAndFlush(run);

        return new JumblingResponse(transactionId, LOGIC_TYPE, List.of(), List.of(),
                optionOrders == null ? List.of() : optionPositions, copyResponses,
                null, null, List.copyOf(keptInPlace), usedLabels, skipped);
    }

    // ==================== sheet parsing ====================

    /** Reads the sheet into one {@link SheetSet} per Set column; throws with every problem found. */
    static List<SheetSet> parseSheet(byte[] excelBytes, JumblingContextResolver.Context ctx) {
        Map<String, String> masterKeyToNumber = new LinkedHashMap<>();
        for (List<String> slice : ctx.questionSlices()) {
            for (String number : slice) {
                masterKeyToNumber.put(key(number), number);
            }
        }

        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(excelBytes))) {
            Sheet sheet = workbook.getSheetAt(0);

            int headerRowIndex = -1;
            int questionCol = -1;
            for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getLastRowNum(), sheet.getFirstRowNum() + 20); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                for (Cell cell : row) {
                    String text = formatter.formatCellValue(cell).trim().replaceAll("\\s+", " ");
                    if (text.equalsIgnoreCase("Question Number")) {
                        headerRowIndex = r;
                        questionCol = cell.getColumnIndex();
                        break;
                    }
                }
                if (headerRowIndex >= 0) {
                    break;
                }
            }
            if (headerRowIndex < 0) {
                throw new IllegalArgumentException(
                        "The sheet has no \"Question Number\" heading — the first column of the chart must be headed Question Number.");
            }

            Row header = sheet.getRow(headerRowIndex);
            Map<Integer, String> setColumns = new LinkedHashMap<>();
            Set<String> seenLabels = new HashSet<>();
            for (Cell cell : header) {
                Matcher m = SET_HEADER.matcher(formatter.formatCellValue(cell).trim());
                if (m.matches()) {
                    String label = m.group(1).toUpperCase(java.util.Locale.ROOT);
                    if (!seenLabels.add(label)) {
                        throw new IllegalArgumentException("Set " + label + " appears twice in the heading row.");
                    }
                    setColumns.put(cell.getColumnIndex(), label);
                }
            }
            if (setColumns.isEmpty()) {
                throw new IllegalArgumentException("The sheet has no set columns — expected headings like Set A, Set B.");
            }

            Map<Integer, Map<String, Integer>> byColumn = new LinkedHashMap<>();
            setColumns.keySet().forEach(c -> byColumn.put(c, new LinkedHashMap<>()));
            List<String> errors = new ArrayList<>();
            Set<String> seenQuestions = new HashSet<>();

            for (int r = headerRowIndex + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                String rawQuestion = row == null ? "" : formatter.formatCellValue(row.getCell(questionCol)).trim();
                if (rawQuestion.isEmpty()) {
                    continue;
                }
                String qKey = key(rawQuestion);
                String master = masterKeyToNumber.get(qKey);
                if (master == null) {
                    errors.add("Row " + (r + 1) + ": question " + rawQuestion + " is not in this paper.");
                    continue;
                }
                if (!seenQuestions.add(master)) {
                    errors.add("Question " + rawQuestion + " is listed more than once (row " + (r + 1) + ").");
                    continue;
                }
                for (Map.Entry<Integer, String> col : setColumns.entrySet()) {
                    String raw = formatter.formatCellValue(row.getCell(col.getKey())).trim();
                    Integer position = positionOf(raw);
                    if (position == null) {
                        errors.add("Row " + (r + 1) + ", Set " + col.getValue() + ": \"" + raw + "\" is not a question number.");
                    } else {
                        byColumn.get(col.getKey()).put(master, position);
                    }
                }
            }

            List<String> missing = masterKeyToNumber.values().stream().filter(q -> !seenQuestions.contains(q)).toList();
            if (!missing.isEmpty()) {
                errors.add("These questions of the paper are missing from the sheet: " + abbreviate(missing) + ".");
            }
            int total = masterKeyToNumber.size();
            for (Map.Entry<Integer, String> col : setColumns.entrySet()) {
                Map<String, Integer> positions = byColumn.get(col.getKey());
                Set<Integer> distinct = new HashSet<>(positions.values());
                if (distinct.size() != positions.size()) {
                    errors.add("Set " + col.getValue() + ": some question numbers are used twice.");
                }
                if (positions.values().stream().anyMatch(p -> p < 1 || p > total)) {
                    errors.add("Set " + col.getValue() + ": numbers must be between 1 and " + total + ".");
                }
            }
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException(joinErrors(errors));
            }

            List<SheetSet> sets = new ArrayList<>();
            for (Map.Entry<Integer, String> col : setColumns.entrySet()) {
                sets.add(new SheetSet(col.getValue(), byColumn.get(col.getKey())));
            }
            return sets;
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read the file as an Excel sheet — upload an .xlsx file.");
        }
    }

    // ==================== sheet -> copy ====================

    /** The master question numbers in the order they appear in the new set. */
    static List<String> newOrder(SheetSet set, List<String> masterOrder) {
        String[] order = new String[masterOrder.size()];
        for (String question : masterOrder) {
            order[set.newPositionByQuestion().get(question) - 1] = question;
        }
        return List.of(order);
    }

    /** The content pages of the paper, in place — a set's pages are filled in order, not moved. */
    static List<Integer> identityPages(JumblingContextResolver.Context ctx) {
        List<Integer> pages = new ArrayList<>(ctx.questionSlices().size());
        for (int p = 1; p <= ctx.questionSlices().size(); p++) {
            pages.add(p);
        }
        return pages;
    }

    /** The least spacing a set may be tightened to — padding above/below question text (bilingual) or
     * the gap between question boxes (single-language), in points. User's decision: 3 pt. */
    static final double MIN_SPACING = 3;

    /** A set's pages: questions per page, and the tighter spacing it needed (null when none). */
    record Plan(List<Integer> sizes, Double tightSpacing) {
    }

    /**
     * Spreads the set's questions, in the sheet's order, over exactly the paper's content pages — the
     * same number of pages as the original (Set A), never fewer and never more. Page breaks are chosen
     * from the questions' real heights so the pages come out as evenly filled as possible; a question
     * is never split across pages and no page is fuller than a page can hold.
     *
     * <p>If the set doesn't fit at the paper's own spacing, the whole set is tightened — one spacing for
     * every question, only as much as needed, never below {@link #MIN_SPACING}: the padding above and
     * below question text (bilingual; the column width doesn't change, so the text wraps the same and
     * the saving is exact) or the gap between question boxes (single-language). If it still doesn't
     * fit, the set is refused with how much room is missing — the page count never changes.
     */
    static Plan planPages(String label, List<String> order, JumblingIdmlAssemblyService.Measure measure,
                          int contentPages, List<String> errors) {
        for (String q : order) {
            if (!measure.heights().containsKey(q)) {
                errors.add("Set " + label + ": question " + q + " was not found in the corrected IDML.");
                return new Plan(List.of(), null);
            }
        }
        if (order.size() < contentPages) {
            errors.add("Set " + label + ": " + order.size() + " questions can't fill " + contentPages + " pages.");
            return new Plan(List.of(), null);
        }

        List<Integer> sizes = partition(order, measure, null, contentPages);
        if (sizes != null) {
            return new Plan(sizes, null);
        }
        double current = measure.bilingual() ? measure.padding() : measure.gap();
        if (current > MIN_SPACING && partition(order, measure, MIN_SPACING, contentPages) != null) {
            // The largest spacing that still fits, to a quarter point (less spacing is always shorter).
            double fits = MIN_SPACING;
            double tooMuch = current;
            while (tooMuch - fits > 0.25) {
                double mid = (fits + tooMuch) / 2;
                if (partition(order, measure, mid, contentPages) != null) {
                    fits = mid;
                } else {
                    tooMuch = mid;
                }
            }
            fits = Math.floor(fits * 4) / 4;
            return new Plan(partition(order, measure, fits, contentPages), fits);
        }

        double spacing = Math.min(current, MIN_SPACING);
        Double tried = current > MIN_SPACING ? spacing : null;
        // The least page (or column) height that would take the set on this many pages.
        double low = measure.capacity();
        double high = measure.capacity() * 4;
        while (high - low > 0.5) {
            double mid = (low + high) / 2;
            if (partition(order, measure.withCapacity(mid), tried, contentPages) != null) {
                high = mid;
            } else {
                low = mid;
            }
        }
        double needed = high;
        long percent = Math.max(1, (long) Math.ceil((needed / measure.capacity() - 1) * 100));
        String room = measure.twoColumns() ? "each column" : "the fullest page";
        errors.add("Set " + label + ": in this order the questions don't fit on " + contentPages + " pages, even with the spacing "
                + "around questions reduced to " + formatPoints(spacing) + " — " + room + " would need about " + Math.round(needed)
                + " pt of " + Math.round(measure.capacity()) + " pt (about " + percent + "% more room). A question can't be split "
                + "across pages, so change the chart or make the paper's questions a little shorter in the IDML.");
        return new Plan(List.of(), null);
    }

    private static String formatPoints(double value) {
        return (value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value)) + " pt";
    }

    /** Running total of the questions' heights in order, at {@code spacing} (null = as the paper is). */
    private static double[] prefix(List<String> order, JumblingIdmlAssemblyService.Measure measure, Double spacing) {
        double[] prefix = new double[order.size() + 1];
        for (int i = 0; i < order.size(); i++) {
            double h = measure.bilingual() ? measure.height(order.get(i), spacing) : measure.heights().get(order.get(i));
            prefix[i + 1] = prefix[i] + h;
        }
        return prefix;
    }

    private static double gap(JumblingIdmlAssemblyService.Measure measure, Double spacing) {
        return !measure.bilingual() && spacing != null ? spacing : measure.gap();
    }

    /**
     * The page breaks that spread the questions over exactly {@code contentPages} pages as evenly as
     * possible (least sum of squared page heights), every page within capacity — or null if they can't fit.
     */
    static List<Integer> partition(List<String> order, JumblingIdmlAssemblyService.Measure measure, Double spacing,
                                   int contentPages) {
        int n = order.size();
        double[] prefix = prefix(order, measure, spacing);
        double gap = gap(measure, spacing);
        double capacity = measure.capacity();
        double inf = Double.POSITIVE_INFINITY;
        double[][] cost = new double[contentPages + 1][n + 1];
        int[][] cut = new int[contentPages + 1][n + 1];
        for (double[] row : cost) {
            java.util.Arrays.fill(row, inf);
        }
        cost[0][0] = 0;
        for (int k = 1; k <= contentPages; k++) {
            for (int i = k; i <= n - (contentPages - k); i++) {
                for (int j = i - 1; j >= k - 1; j--) {
                    double h = pageHeight(prefix, j, i, gap);
                    boolean fits = measure.twoColumns() ? fitsInTwoColumns(prefix, j, i, gap, capacity) : h <= capacity + 0.01;
                    if (!fits) {
                        break; // adding more questions to this page only makes it taller (no slack: a page never overflows)
                    }
                    if (cost[k - 1][j] == inf) {
                        continue;
                    }
                    double c = cost[k - 1][j] + h * h;
                    if (c < cost[k][i]) {
                        cost[k][i] = c;
                        cut[k][i] = j;
                    }
                }
            }
        }
        if (cost[contentPages][n] == inf) {
            return null;
        }
        Integer[] sizes = new Integer[contentPages];
        int i = n;
        for (int k = contentPages; k >= 1; k--) {
            int j = cut[k][i];
            sizes[k - 1] = i - j;
            i = j;
        }
        return List.of(sizes);
    }

    /**
     * Whether questions {@code from}..{@code to} (exclusive) fit on one two-column page: down the left
     * column until the next one would run past the bottom, then down the right — exactly as the export
     * places them.
     */
    static boolean fitsInTwoColumns(double[] prefix, int from, int to, double gap, double columnHeight) {
        double used = 0;
        int inColumn = 0;
        boolean right = false;
        for (int q = from; q < to; q++) {
            double h = prefix[q + 1] - prefix[q];
            double needed = used + (inColumn > 0 ? gap : 0) + h;
            if (needed > columnHeight + 0.01) {
                if (right || inColumn == 0) {
                    return false;
                }
                right = true;
                used = 0;
                inColumn = 0;
                needed = h;
                if (needed > columnHeight + 0.01) {
                    return false;
                }
            }
            used = needed;
            inColumn++;
        }
        return true;
    }

    /** Height of a page holding questions {@code from} (inclusive) to {@code to} (exclusive). */
    private static double pageHeight(double[] prefix, int from, int to, double gap) {
        return prefix[to] - prefix[from] + gap * (to - from - 1);
    }

    /**
     * Each question's option order in one set: the set's option order for the {@code firstPageCount}
     * questions on its page 1 (filtered to the letters each question has), the question's own order for
     * every other question — and for a page-1 question with a pinned option, which is added to
     * {@code keptInPlace}.
     */
    static Map<String, List<String>> firstPageOptionOrders(List<String> questionOrder, int firstPageCount,
                                                           List<String> setOptionOrder, JumblingContextResolver.Context ctx,
                                                           java.util.Set<String> keptInPlace) {
        Map<String, List<String>> result = new java.util.LinkedHashMap<>();
        for (int i = 0; i < questionOrder.size(); i++) {
            String q = questionOrder.get(i);
            List<String> own = ctx.optionLabelsByQuestionNumber().getOrDefault(q, List.of());
            if (i >= firstPageCount) {
                result.put(q, own);
            } else if (ctx.optionsKeptInPlace().contains(q)) {
                keptInPlace.add(q);
                result.put(q, own);
            } else {
                result.put(q, PageReorderAlgorithm.filterToPresent(setOptionOrder, own));
            }
        }
        return result;
    }

    // ==================== helpers ====================

    /** "01", "1", "1." and a numeric cell 1.0 are all question 1. */
    static String key(String number) {
        String t = number.trim().replaceAll("[.\\s]+$", "");
        return t.matches("\\d+") ? t.replaceFirst("^0+(?=\\d)", "") : t.toLowerCase(java.util.Locale.ROOT);
    }

    private static Integer positionOf(String raw) {
        String t = raw.trim().replaceAll("[.\\s]+$", "");
        if (!t.matches("\\d{1,6}")) {
            return null;
        }
        return Integer.parseInt(t);
    }

    private static String abbreviate(List<String> items) {
        return items.size() <= 12 ? String.join(", ", items)
                : String.join(", ", items.subList(0, 12)) + " … (" + items.size() + " in all)";
    }

    private static String joinErrors(List<String> errors) {
        List<String> shown = errors.size() > MAX_ERRORS_SHOWN ? errors.subList(0, MAX_ERRORS_SHOWN) : errors;
        return String.join(" ", shown) + (errors.size() > MAX_ERRORS_SHOWN
                ? " … and " + (errors.size() - MAX_ERRORS_SHOWN) + " more problem(s)." : "");
    }
}
