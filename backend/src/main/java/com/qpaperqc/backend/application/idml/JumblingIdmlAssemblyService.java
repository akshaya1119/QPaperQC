package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Physically reassembles one jumbling copy's real IDML file — takes the actual human-corrected
 * donor file (real placed images, cover pages, manual text fixes intact) and rearranges its real
 * content to match a {@link JumblingRunCopy}'s computed page/question/option order, rather than
 * regenerating fresh from Master Content (which would discard everything the human fixed).
 *
 * <p><b>Key simplification this relies on</b>: the jumbling model never moves a question across
 * pages — page reorder relocates whole page-blocks with their original question set intact, and
 * question/option reordering is always confined within one page's own content. So this never
 * splices content between different Story/Table files, only:
 * <ul>
 *   <li>Page reorder: move whole {@code Spreads/Spread_*.xml} files to new geometric positions
 *       (content untouched) — determined by sorting all spreads by their real {@code ItemTransform}
 *       Y value, the only always-present geometric signal (and the exact convention {@link
 *       IdmlTemplateGenerator} itself uses for pagination).</li>
 *   <li>Question reorder (Bilingual): reorder {@code <Row>}/{@code <Cell>} blocks within that
 *       page's own Table — same file, never touching another page's.</li>
 *   <li>Question reorder (Single): reposition each question's own independent {@code <TextFrame>}
 *       to its new Y slot on the same Spread — its own Story's content is untouched, only which
 *       Y-slot presents it changes.</li>
 *   <li>Option reorder: reorder the {@code (A) text} / {@code (B) text} runs inside one question's
 *       own options paragraph — same cell/story, narrowest scope.</li>
 * </ul>
 *
 * <p><b>Known limitation</b>: option-text extraction assumes each option's full text sits in one
 * contiguous {@code <Content>} run. A human hand-formatting part of one option's text in InDesign
 * (e.g. mid-word bold) would split it into multiple runs this doesn't expect, and that formatting
 * could be lost on reorder. This is genuinely new, unvalidated-by-a-real-round-trip territory —
 * expect at least one further correction round once a real assembled copy is opened in InDesign,
 * the same way every other IDML-writing milestone in this project needed one.
 */
@Service
public class JumblingIdmlAssemblyService {

    private static final Pattern SPREAD_Y = Pattern.compile("ItemTransform=\"1 0 0 1 0 ([\\-0-9.]+)\"");
    private static final Pattern PAGE_TAG = Pattern.compile("<Page Self=\"([^\"]*)\"[^>]*Name=\"([^\"]*)\"[^>]*>");
    private static final Pattern DESCRIPTOR_LONG = Pattern.compile("(<ListItem type=\"long\">)\\d+(</ListItem>)");
    private static final Pattern TABLE_TAG = Pattern.compile("<Table Self=\"([^\"]*)\"([^>]*)BodyRowCount=\"(\\d+)\"(.*?)>", Pattern.DOTALL);
    private static final Pattern ROW_BLOCK = Pattern.compile("<Row ([^>]*)/>");
    private static final Pattern CELL_BLOCK = Pattern.compile("<Cell ([^>]*)>(.*?)</Cell>", Pattern.DOTALL);
    private static final Pattern TEXT_FRAME_BLOCK = Pattern.compile(
            "<TextFrame Self=\"([^\"]*)\"[^>]*ParentStory=\"([^\"]*)\"[^>]*ItemTransform=\"1 0 0 1 ([\\-0-9.]+) ([\\-0-9.]+)\"[^>]*>(.*?)</TextFrame>",
            Pattern.DOTALL);
    private static final Pattern CONTENT_TAG = Pattern.compile("<Content>([^<]*)</Content>");
    private static final Pattern STEM_STYLE_MARKER = Pattern.compile("ParagraphStyle/(number|Number Hindi)\"");

    /** One real physical page in the donor, in reading order (sorted by Y). */
    private record SpreadInfo(String path, String xml) {
    }

    /** {@code questionNumbers} is this page's real content, in its ORIGINAL row/frame order —
     * derived from the real file itself, never from a separately computed theoretical model, so
     * assembly is self-contained and can't drift from what's actually in the donor. */
    private record PageContent(String spreadPath, String spreadXml, List<String> questionNumbers, boolean bilingual,
                               List<String> tableStoryIds) {
        /** A page whose questions are table rows: bilingual (one two-language table), or a two-column
         * single-language page (a one-column table down each side, {@code tableStoryIds} left first). */
        PageContent(String spreadPath, String spreadXml, List<String> questionNumbers, boolean bilingual) {
            this(spreadPath, spreadXml, questionNumbers, bilingual, List.of());
        }

        boolean twoTables() {
            return tableStoryIds.size() == 2;
        }
    }

    public byte[] assemble(byte[] donorBytes, JumblingRunCopy copy, int frontCoverPageCount, int backCoverPageCount) {
        return assemble(donorBytes, copy, frontCoverPageCount, backCoverPageCount, null);
    }

    /**
     * Assembles one jumbled copy while preserving (or replacing with freshly rendered, series-adapted)
     * booklet front and back cover pages when {@code coverPages} is provided.
     */
    public byte[] assemble(byte[] donorBytes, JumblingRunCopy copy, int frontCoverPageCount, int backCoverPageCount,
                           CoverPageDesignService.ResolvedCoverPages coverPages) {
        try {
            Map<String, byte[]> files = unzip(donorBytes);

            // An IDML imported with Facing Pages on (before import refused such files) — say what to change.
            IdmlPackageReader.requireOnePagePerSpread(files);
            List<SpreadInfo> sortedSpreads = allSpreadsSortedByY(files);
            int contentPages = copy.getPageOrder().size();
            int totalPages = sortedSpreads.size();
            if (frontCoverPageCount + contentPages > totalPages) {
                throw new IllegalStateException("Donor file has fewer pages (" + totalPages
                        + ") than front covers + content pages (" + (frontCoverPageCount + contentPages) + ") expect");
            }

            List<SpreadInfo> frontCovers = sortedSpreads.subList(0, frontCoverPageCount);
            List<SpreadInfo> contentSpreads = sortedSpreads.subList(frontCoverPageCount, frontCoverPageCount + contentPages);
            List<SpreadInfo> rest = sortedSpreads.subList(frontCoverPageCount + contentPages, totalPages);

            List<PageContent> originalPageContents = contentSpreads.stream()
                    .map(s -> parsePageContent(s, files))
                    .toList();

            // New numbers follow the paper's own style: "1." stays unpadded, "01." keeps its width.
            boolean padded = copy.getQuestionOrder().stream().anyMatch(q -> q.length() > 1 && q.startsWith("0"));
            int numberWidth = padded ? copy.getQuestionOrder().stream().mapToInt(String::length).max().orElse(1) : 1;

            List<String> newContentSpreadPaths = new ArrayList<>(contentPages);
            boolean crossPage = !copy.getPageSizes().isEmpty();
            if (crossPage) {
                newContentSpreadPaths.addAll(assembleCrossPage(copy, originalPageContents, numberWidth, files));
            }
            int cursor = 0;
            for (int masterPageNumber : crossPage ? List.<Integer>of() : copy.getPageOrder()) {
                PageContent original = originalPageContents.get(masterPageNumber - 1);
                int pageQuestionCount = original.questionNumbers().size();
                List<String> targetOrder = copy.getQuestionOrder().subList(cursor, cursor + pageQuestionCount);
                List<String> optionOrderSlice = copy.getOptionOrder().isEmpty() ? null
                        : copy.getOptionOrder().subList(cursor, cursor + pageQuestionCount);
                Map<String, String> newNumbers = new LinkedHashMap<>();
                for (int i = 0; i < pageQuestionCount; i++) {
                    newNumbers.put(targetOrder.get(i), number(cursor + i + 1, numberWidth));
                }
                Map<String, List<String>> optionOrderByQuestion = optionOrderSlice == null ? null : new LinkedHashMap<>();
                if (optionOrderSlice != null) {
                    for (int i = 0; i < pageQuestionCount; i++) {
                        optionOrderByQuestion.put(targetOrder.get(i), splitCsv(optionOrderSlice.get(i)));
                    }
                }
                cursor += pageQuestionCount;

                // Numbering is global across the whole paper, not page-relative — even when this
                // page's own within-page order is unchanged, its questions still need renumbering
                // whenever the page itself landed at a different position in the document (i.e.
                // whenever any earlier page's question count differs, shifting this page's cursor).
                boolean numbersUnchanged = newNumbers.entrySet().stream().allMatch(e -> e.getKey().equals(e.getValue()));
                boolean needsSurgery = !targetOrder.equals(original.questionNumbers()) || optionOrderByQuestion != null || !numbersUnchanged;
                if (!needsSurgery) {
                    newContentSpreadPaths.add(original.spreadPath());
                } else {
                    String newPath = rebuildPage(original, targetOrder, newNumbers, optionOrderByQuestion, files);
                    newContentSpreadPaths.add(newPath);
                }
            }

            List<String> finalSequence = new ArrayList<>();
            List<String> addedStoryIds = new ArrayList<>();
            List<String> removedSpreadPaths = new ArrayList<>();
            List<CoverPageItem> frontCoverItems = coverPages == null ? List.of() : coverPages.frontPageItems();
            List<CoverPageItem> backCoverItems = coverPages == null ? List.of() : coverPages.backPageItems();
            boolean hasDesignedFront = !frontCoverItems.isEmpty();
            boolean hasDesignedBack = !backCoverItems.isEmpty();

            String donorLayer = extractAttrFromSpreads(sortedSpreads, "ItemLayer=\"([^\"]*)\"", "uba");
            String donorMaster = extractAttrFromSpreads(sortedSpreads, "AppliedMaster=\"([^\"]*)\"", "ubb");
            String donorAltLayout = extractAttrFromSpreads(sortedSpreads, "AppliedAlternateLayout=\"([^\"]*)\"", "ub5");
            int[] coverIdCounter = {0};
            java.util.function.Function<String, String> nextCoverId = prefix -> {
                String candidate;
                do {
                    candidate = prefix + String.format("%05x", ++coverIdCounter[0]);
                } while (files.containsKey("Stories/Story_" + candidate + ".xml")
                        || files.containsKey("Spreads/Spread_" + candidate + ".xml"));
                return candidate;
            };

            if (hasDesignedFront) {
                int replaceFront = Math.min(frontCovers.size(), frontCoverItems.size());
                for (int i = 0; i < replaceFront; i++) {
                    removedSpreadPaths.add(frontCovers.get(i).path());
                }
                TreeMap<String, byte[]> newCoverStories = new TreeMap<>();
                List<String> frontBlobs = IdmlCoverPageBuilder.buildPagesFrames(
                        frontCoverItems, coverPages.design().bilingual(), coverPages.design().series(),
                        nextCoverId, newCoverStories, addedStoryIds);
                newCoverStories.forEach(files::put);
                for (String framesXml : frontBlobs) {
                    if (!"uba".equals(donorLayer)) {
                        framesXml = framesXml.replace("ItemLayer=\"uba\"", "ItemLayer=\"" + donorLayer + "\"");
                    }
                    String spreadId = nextCoverId.apply("cvrs");
                    String pageId = nextCoverId.apply("cvrp");
                    String spreadPath = "Spreads/Spread_" + spreadId + ".xml";
                    files.put(spreadPath, IdmlTemplateGenerator.spreadXml(
                            spreadId, pageId, "1", framesXml, 0, 1, true, donorMaster, donorAltLayout)
                            .getBytes(StandardCharsets.UTF_8));
                    finalSequence.add(spreadPath);
                }
                // Keep any remaining front spare slots (e.g. Page 2 empty page inside a 1-front cover!)
                for (int i = replaceFront; i < frontCovers.size(); i++) {
                    finalSequence.add(frontCovers.get(i).path());
                }
            } else {
                frontCovers.forEach(s -> finalSequence.add(s.path()));
            }

            finalSequence.addAll(newContentSpreadPaths);

            if (hasDesignedBack) {
                int dropBackCount = Math.min(rest.size(), backCoverItems.size());
                int keepRest = rest.size() - dropBackCount;
                for (int i = 0; i < keepRest; i++) {
                    finalSequence.add(rest.get(i).path());
                }
                for (int i = keepRest; i < rest.size(); i++) {
                    removedSpreadPaths.add(rest.get(i).path());
                }
                TreeMap<String, byte[]> newCoverStories = new TreeMap<>();
                List<String> backBlobs = IdmlCoverPageBuilder.buildPagesFrames(
                        backCoverItems, coverPages.design().bilingual(), coverPages.design().series(),
                        nextCoverId, newCoverStories, addedStoryIds);
                newCoverStories.forEach(files::put);
                for (String framesXml : backBlobs) {
                    if (!"uba".equals(donorLayer)) {
                        framesXml = framesXml.replace("ItemLayer=\"uba\"", "ItemLayer=\"" + donorLayer + "\"");
                    }
                    String spreadId = nextCoverId.apply("cvrs");
                    String pageId = nextCoverId.apply("cvrp");
                    String spreadPath = "Spreads/Spread_" + spreadId + ".xml";
                    files.put(spreadPath, IdmlTemplateGenerator.spreadXml(
                            spreadId, pageId, "1", framesXml, 0, 1, true, donorMaster, donorAltLayout)
                            .getBytes(StandardCharsets.UTF_8));
                    finalSequence.add(spreadPath);
                }
            } else {
                rest.forEach(s -> finalSequence.add(s.path()));
            }

            removedSpreadPaths.forEach(files::remove);
            renumberSpreads(finalSequence, files);
            rewriteDesignmapSpreadOrder(files, finalSequence);
            if (!addedStoryIds.isEmpty()) {
                registerNewStoriesInDesignmap(files, addedStoryIds);
            }
            if (hasDesignedFront || hasDesignedBack) {
                updateDesignmapSection(files, finalSequence);
            }

            return writeIdmlZip(files);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to assemble jumbled IDML copy", e);
        }
    }

    // ==================== page parsing (real, original order) ====================

    private List<SpreadInfo> allSpreadsSortedByY(Map<String, byte[]> files) {
        List<SpreadInfo> spreads = new ArrayList<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Spreads/") && entry.getKey().endsWith(".xml")) {
                spreads.add(new SpreadInfo(entry.getKey(), new String(entry.getValue(), StandardCharsets.UTF_8)));
            }
        }
        return spreads.stream()
                .sorted(Comparator.comparingDouble(s -> spreadY(s.xml())))
                .toList();
    }

    private double spreadY(String spreadXml) {
        Matcher m = SPREAD_Y.matcher(spreadXml);
        if (!m.find()) {
            throw new IllegalStateException("Could not find a Spread ItemTransform Y value — unexpected donor structure");
        }
        return Double.parseDouble(m.group(1));
    }

    /** A page is Bilingual (one shared Table) if its Spread has exactly one TextFrame and that
     * frame's own Story contains a {@code <Table>} — checking the Spread's own XML for "&lt;Table"
     * is wrong, since the Table always lives in the referenced Story file, never the Spread file
     * itself; that was this method's first, buggy version, caught by
     * {@code JumblingIdmlAssemblyServiceTest} before it ever reached a real file. */
    private PageContent parsePageContent(SpreadInfo spread, Map<String, byte[]> files) {
        List<String> frameStoryIds = new ArrayList<>();
        Matcher frameMatcher = Pattern.compile("<TextFrame [^>]*ParentStory=\"([^\"]*)\"").matcher(spread.xml());
        while (frameMatcher.find()) {
            frameStoryIds.add(frameMatcher.group(1));
        }

        if (frameStoryIds.size() == 1) {
            byte[] storyBytes = files.get("Stories/Story_" + frameStoryIds.get(0) + ".xml");
            if (storyBytes != null) {
                String storyXml = new String(storyBytes, StandardCharsets.UTF_8);
                if (storyXml.contains("<Table ")) {
                    return new PageContent(spread.path(), spread.xml(), bilingualQuestionOrder(storyXml), true,
                            List.of(frameStoryIds.get(0)));
                }
            }
        }
        if (frameStoryIds.size() == 2) {
            // Two columns of a single-language paper: a one-column table down each side.
            List<Object[]> tables = new ArrayList<>(); // [right?, storyId]
            Matcher m = TEXT_FRAME_BLOCK.matcher(spread.xml());
            while (m.find()) {
                byte[] storyBytes = files.get("Stories/Story_" + m.group(2) + ".xml");
                if (storyBytes != null && new String(storyBytes, StandardCharsets.UTF_8).contains("<Table ")) {
                    FrameBox box = FrameBox.of(Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)), m.group(5));
                    tables.add(new Object[] {box.right(), m.group(2)});
                }
            }
            if (tables.size() == 2 && (boolean) tables.get(0)[0] != (boolean) tables.get(1)[0]) {
                tables.sort(Comparator.comparing(t -> (Boolean) t[0]));
                List<String> ids = List.of((String) tables.get(0)[1], (String) tables.get(1)[1]);
                List<String> order = new ArrayList<>();
                for (String id : ids) {
                    order.addAll(bilingualQuestionOrder(new String(files.get("Stories/Story_" + id + ".xml"), StandardCharsets.UTF_8)));
                }
                return new PageContent(spread.path(), spread.xml(), order, true, ids);
            }
        }
        List<String> questionNumbers = singleQuestionOrder(spread.xml(), files);
        return new PageContent(spread.path(), spread.xml(), questionNumbers, false);
    }

    private List<String> bilingualQuestionOrder(String storyXml) {
        TreeMap<Integer, String> col0ByRow = col0BodiesByRow(storyXml);
        List<String> order = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : col0ByRow.entrySet()) {
            if (isStemRow(entry.getValue())) {
                String qn = questionNumberFrom(entry.getValue());
                if (qn != null) {
                    order.add(qn);
                }
            }
        }
        return order;
    }

    private TreeMap<Integer, String> col0BodiesByRow(String storyXml) {
        TreeMap<Integer, String> result = new TreeMap<>();
        Matcher m = CELL_BLOCK.matcher(storyXml);
        while (m.find()) {
            String name = attr(m.group(1), "Name");
            if (name == null) {
                continue;
            }
            String[] parts = name.split(":");
            if (parts.length != 2 || !"0".equals(parts[0])) {
                continue;
            }
            result.put(Integer.parseInt(parts[1]), m.group(2));
        }
        return result;
    }

    private boolean isStemRow(String cellBody) {
        return STEM_STYLE_MARKER.matcher(cellBody).find();
    }

    private List<String> singleQuestionOrder(String spreadXml, Map<String, byte[]> files) {
        List<String> order = new ArrayList<>();
        Matcher m = TEXT_FRAME_BLOCK.matcher(spreadXml);
        List<Object[]> frames = new ArrayList<>(); // [column (0 left, 1 right), y (Double), parentStory (String)]
        while (m.find()) {
            double y = Double.parseDouble(m.group(4));
            FrameBox box = FrameBox.of(Double.parseDouble(m.group(3)), y, m.group(5));
            frames.add(new Object[]{box.right() ? 1 : 0, y, m.group(2)});
        }
        // Down the left column, then down the right (a one-column page: top to bottom).
        frames.sort(Comparator.<Object[]>comparingInt(f -> (int) f[0]).thenComparingDouble(f -> (double) f[1]));
        for (Object[] frame : frames) {
            String storyId = (String) frame[2];
            byte[] storyBytes = files.get("Stories/Story_" + storyId + ".xml");
            if (storyBytes == null) {
                continue;
            }
            String qn = questionNumberFrom(IdmlTemplateGenerator.withoutGroupHeadings(new String(storyBytes, StandardCharsets.UTF_8)));
            if (qn != null) {
                order.add(qn);
            }
        }
        return order;
    }

    /** Same convention as {@link IdmlTemplateGenerator}: {@code "{qnum}.\t{text}"}. */
    private String questionNumberFrom(String xmlFragment) {
        return IdmlStemNumber.find(xmlFragment);
    }

    // ==================== rebuilding a page that needs within-page surgery ====================

    private String rebuildPage(PageContent original, List<String> targetOrder, Map<String, String> newNumbers,
                                Map<String, List<String>> optionOrderByQuestion, Map<String, byte[]> files) {
        if (original.twoTables()) {
            List<BilingualParsed> own = parseTables(original, new LinkedHashMap<>(files));
            double capacity = Math.max(IdmlPagePlanner.PAGE_CONTENT_HEIGHT,
                    own.stream().mapToDouble(BilingualParsed::totalHeight).max().orElse(0));
            rebuildTwoTables(own, qn -> own.stream().filter(t -> t.rowIndicesByQuestion().containsKey(qn)).findFirst()
                            .orElseThrow(() -> new IllegalStateException("Question " + qn + " not found on this page in the donor file")),
                    targetOrder, newNumbers, optionOrderByQuestion, null, capacity, "This page", files);
            return original.spreadPath();
        }
        if (original.bilingual()) {
            return rebuildBilingualPage(original, targetOrder, newNumbers, optionOrderByQuestion, files);
        }
        return rebuildSinglePage(original, targetOrder, newNumbers, optionOrderByQuestion, files);
    }

    private String rebuildBilingualPage(PageContent original, List<String> targetOrder, Map<String, String> newNumbers,
                                         Map<String, List<String>> optionOrderByQuestion, Map<String, byte[]> files) {
        Matcher storyIdMatcher = Pattern.compile("ParentStory=\"([^\"]*)\"").matcher(original.spreadXml());
        if (!storyIdMatcher.find()) {
            throw new IllegalStateException("Bilingual page spread has no TextFrame/ParentStory: " + original.spreadPath());
        }
        String storyPath = "Stories/Story_" + storyIdMatcher.group(1) + ".xml";
        String storyXml = new String(files.get(storyPath), StandardCharsets.UTF_8);

        TreeMap<Integer, String> rowTagByIndex = new TreeMap<>();
        Matcher rowMatcher = ROW_BLOCK.matcher(storyXml);
        while (rowMatcher.find()) {
            String attrs = rowMatcher.group(1);
            String name = attr(attrs, "Name");
            if (name != null) {
                rowTagByIndex.put(Integer.parseInt(name), attrs);
            }
        }

        Map<String, String> cellBodyByColRow = new LinkedHashMap<>(); // "col:row" -> body
        Map<String, String> cellAttrsByColRow = new LinkedHashMap<>();
        Matcher cellMatcher = CELL_BLOCK.matcher(storyXml);
        while (cellMatcher.find()) {
            String attrs = cellMatcher.group(1);
            String name = attr(attrs, "Name");
            if (name != null) {
                cellAttrsByColRow.put(name, attrs);
                cellBodyByColRow.put(name, cellMatcher.group(2));
            }
        }

        // Heading rows (heading-row layout) stay where they are on the page: the heading above slot k
        // is still above slot k after the shuffle, whichever question now sits there.
        TreeMap<Integer, String> col0ByRow = col0BodiesByRow(storyXml);
        Map<String, List<Integer>> rowIndicesByQuestion = new LinkedHashMap<>();
        List<List<Integer>> headingRowsBySlot = new ArrayList<>();
        List<Integer> pendingHeadingRows = new ArrayList<>();
        String currentQuestion = null;
        for (Map.Entry<Integer, String> entry : col0ByRow.entrySet()) {
            if (IdmlTemplateGenerator.hasGroupHeading(entry.getValue())) {
                pendingHeadingRows.add(entry.getKey());
                continue;
            }
            if (isStemRow(entry.getValue())) {
                currentQuestion = questionNumberFrom(entry.getValue());
                rowIndicesByQuestion.put(currentQuestion, new ArrayList<>());
                headingRowsBySlot.add(pendingHeadingRows);
                pendingHeadingRows = new ArrayList<>();
            }
            if (currentQuestion != null) {
                rowIndicesByQuestion.get(currentQuestion).add(entry.getKey());
            }
        }

        StringBuilder newRowsXml = new StringBuilder();
        StringBuilder newCellsXml = new StringBuilder();
        int newIndex = 0;
        for (int slot = 0; slot < targetOrder.size(); slot++) {
            String qn = targetOrder.get(slot);
            List<Integer> originalRowIndices = rowIndicesByQuestion.get(qn);
            if (originalRowIndices == null) {
                throw new IllegalStateException("Question " + qn + " not found on this page in the donor file");
            }
            List<Integer> rowIndices = new ArrayList<>(slot < headingRowsBySlot.size() ? headingRowsBySlot.get(slot) : List.of());
            int headingCount = rowIndices.size();
            rowIndices.addAll(originalRowIndices);
            if (slot == targetOrder.size() - 1) {
                rowIndices.addAll(pendingHeadingRows); // trailing heading rows, if a reviewer left any
            }
            String newQn = newNumbers.get(qn);
            List<String> optOrder = optionOrderByQuestion == null ? null : optionOrderByQuestion.get(qn);
            for (int r = 0; r < rowIndices.size(); r++) {
                int origRowIdx = rowIndices.get(r);
                boolean headingRow = r < headingCount || r >= headingCount + originalRowIndices.size();
                String rowAttrs = rowTagByIndex.get(origRowIdx).replaceFirst("Name=\"[^\"]*\"", "Name=\"" + newIndex + "\"");
                newRowsXml.append("\t\t\t\t\t<Row ").append(rowAttrs).append("/>\n");
                for (String col : List.of("0", "1")) {
                    String key = col + ":" + origRowIdx;
                    String body = cellBodyByColRow.get(key);
                    String attrs = cellAttrsByColRow.get(key);
                    if (body == null || attrs == null) {
                        continue;
                    }
                    String newBody = body;
                    if (!headingRow) {
                        newBody = renumberStem(body, newQn);
                        if (optOrder != null) {
                            newBody = reorderOptions(newBody, optOrder);
                        }
                    }
                    String newAttrs = attrs.replaceFirst("Name=\"[^\"]*\"", "Name=\"" + col + ":" + newIndex + "\"");
                    newCellsXml.append("\t\t\t\t\t<Cell ").append(newAttrs).append(">").append(newBody).append("</Cell>\n");
                }
                newIndex++;
            }
        }

        Matcher tableMatcher = TABLE_TAG.matcher(storyXml);
        if (!tableMatcher.find()) {
            throw new IllegalStateException("No <Table> found in bilingual story " + storyPath);
        }
        String newTableOpenTag = "<Table Self=\"" + tableMatcher.group(1) + "\"" + tableMatcher.group(2)
                + "BodyRowCount=\"" + newIndex + "\"" + tableMatcher.group(4) + ">";

        int tableEnd = storyXml.indexOf("</Table>");
        if (tableEnd < 0) {
            throw new IllegalStateException("No closing </Table> found in " + storyPath);
        }
        String newStoryXml = storyXml.substring(0, tableMatcher.start()) + newTableOpenTag
                + "\n" + newRowsXml + columnsXmlFrom(storyXml) + "\n" + newCellsXml
                + storyXml.substring(tableEnd);

        files.put(storyPath, newStoryXml.getBytes(StandardCharsets.UTF_8));
        return original.spreadPath();
    }

    private String columnsXmlFrom(String storyXml) {
        Matcher m = Pattern.compile("(<Column [^>]*/>\\s*)+").matcher(storyXml);
        return m.find() ? m.group() : "";
    }

    private String rebuildSinglePage(PageContent original, List<String> targetOrder, Map<String, String> newNumbers,
                                      Map<String, List<String>> optionOrderByQuestion, Map<String, byte[]> files) {
        Map<String, String> parentStoryByQuestion = new LinkedHashMap<>();
        Map<String, FrameBox> boxByStory = new LinkedHashMap<>();
        Matcher m = TEXT_FRAME_BLOCK.matcher(original.spreadXml());
        while (m.find()) {
            String storyId = m.group(2);
            boxByStory.putIfAbsent(storyId, FrameBox.of(Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)), m.group(5)));
            byte[] storyBytes = files.get("Stories/Story_" + storyId + ".xml");
            if (storyBytes == null) {
                continue;
            }
            String qn = questionNumberFrom(IdmlTemplateGenerator.withoutGroupHeadings(new String(storyBytes, StandardCharsets.UTF_8)));
            if (qn != null) {
                parentStoryByQuestion.put(qn, storyId);
            }
        }

        // Heading paragraphs stay with their slot, like the bilingual heading rows: read them from
        // every story first, before any story is rewritten.
        List<String> headingBySlot = new ArrayList<>();
        for (String originalQn : original.questionNumbers()) {
            String storyId = parentStoryByQuestion.get(originalQn);
            byte[] storyBytes = storyId == null ? null : files.get("Stories/Story_" + storyId + ".xml");
            StringBuilder headings = new StringBuilder();
            if (storyBytes != null) {
                Matcher h = IdmlTemplateGenerator.GROUP_HEADING_PARAGRAPH.matcher(new String(storyBytes, StandardCharsets.UTF_8));
                while (h.find()) {
                    headings.append(h.group());
                }
            }
            headingBySlot.add(headings.toString());
        }

        // Each question keeps its own box — including a height the visual-QC reviewer changed in
        // InDesign. The boxes are stacked in the new order from where the page's first box started,
        // with the gaps the page had between its slots (never negative, so boxes can't overlap):
        // the page uses the same space as before, only in a different order.
        List<FrameBox> originalSlots = new ArrayList<>();
        for (String originalQn : original.questionNumbers()) {
            String storyId = parentStoryByQuestion.get(originalQn);
            if (storyId != null) {
                originalSlots.add(boxByStory.get(storyId));
            }
        }
        originalSlots.sort(java.util.Comparator.comparingDouble(FrameBox::top));
        double nextTop = originalSlots.isEmpty()
                ? IdmlTemplateGenerator.PAGE_TY + IdmlTemplateGenerator.MARGIN_TOP : originalSlots.get(0).top();
        // A two-column page (single-language papers): the new order goes down the left column, then
        // down the right, each column starting where the page's first box did.
        boolean twoColumns = originalSlots.stream().anyMatch(FrameBox::right);
        double columnTop = nextTop;
        double leftEdge = originalSlots.stream().filter(b -> !b.right()).mapToDouble(FrameBox::left).min()
                .orElse(IdmlTemplateGenerator.PAGE_TX + IdmlTemplateGenerator.MARGIN_LEFT);
        double rightEdge = originalSlots.stream().filter(FrameBox::right).mapToDouble(FrameBox::left).min()
                .orElse(IdmlTemplateGenerator.RIGHT_COLUMN_X);
        boolean inRight = false;
        int inColumn = 0;

        String newSpreadXml = original.spreadXml();
        for (int i = 0; i < targetOrder.size(); i++) {
            String qn = targetOrder.get(i);
            String storyId = parentStoryByQuestion.get(qn);
            if (storyId == null) {
                throw new IllegalStateException("Question " + qn + " not found on this page in the donor file");
            }
            FrameBox box = boxByStory.get(storyId);
            if (twoColumns) {
                if (!inRight && inColumn > 0 && nextTop + box.height() > IdmlTemplateGenerator.CONTENT_BOTTOM) {
                    inRight = true;
                    nextTop = columnTop;
                    inColumn = 0;
                }
                if (inRight && inColumn > 0 && nextTop + box.height() > IdmlTemplateGenerator.CONTENT_BOTTOM) {
                    throw new IllegalStateException("Q" + qn + " no longer fits on its page in the new order — the page's"
                            + " two columns are too full (were question boxes made taller in InDesign?). Make room on"
                            + " that page in InDesign and import the file again.");
                }
                newSpreadXml = rewriteFrameXY(newSpreadXml, storyId, (inRight ? rightEdge : leftEdge) - box.minAnchorX(),
                        nextTop - box.minAnchorY());
                nextTop += box.height() + IdmlTemplateGenerator.SINGLE_BOX_GAP;
                inColumn++;
            } else {
                newSpreadXml = rewriteFrameY(newSpreadXml, storyId, nextTop - box.minAnchorY());
                double gapAfterSlot = i + 1 < originalSlots.size()
                        ? Math.max(0, originalSlots.get(i + 1).top() - originalSlots.get(i).bottom()) : 0;
                nextTop += box.height() + gapAfterSlot;
            }

            String storyPath = "Stories/Story_" + storyId + ".xml";
            String storyXml = new String(files.get(storyPath), StandardCharsets.UTF_8);
            storyXml = IdmlTemplateGenerator.withoutGroupHeadings(storyXml);
            storyXml = renumberStem(storyXml, newNumbers.get(qn));
            if (optionOrderByQuestion != null && optionOrderByQuestion.get(qn) != null) {
                storyXml = reorderOptions(storyXml, optionOrderByQuestion.get(qn));
            }
            storyXml = withHeadingFirst(storyXml, i < headingBySlot.size() ? headingBySlot.get(i) : "");
            files.put(storyPath, storyXml.getBytes(StandardCharsets.UTF_8));
        }

        files.put(original.spreadPath(), newSpreadXml.getBytes(StandardCharsets.UTF_8));
        return original.spreadPath();
    }

    private static final Pattern FRAME_ANCHOR = Pattern.compile("<PathPointType Anchor=\"([\\-0-9.]+) ([\\-0-9.]+)\"");

    /** A question's text frame on its page: {@code x}/{@code y} are its ItemTransform's, the anchors
     * its box corners relative to that — InDesign may resize a box by moving either. */
    private record FrameBox(double x, double y, double minAnchorX, double maxAnchorX, double minAnchorY, double maxAnchorY) {
        static FrameBox of(double x, double y, String frameBody) {
            double minX = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            Matcher a = FRAME_ANCHOR.matcher(frameBody);
            while (a.find()) {
                double vx = Double.parseDouble(a.group(1));
                double v = Double.parseDouble(a.group(2));
                minX = Math.min(minX, vx);
                maxX = Math.max(maxX, vx);
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            return min == Double.MAX_VALUE ? new FrameBox(x, y, 0, 0, 0, 0) : new FrameBox(x, y, minX, maxX, min, max);
        }

        double left() {
            return x + minAnchorX;
        }

        /** In the right-hand column of a two-column page. */
        boolean right() {
            return maxAnchorX > minAnchorX && IdmlTemplateGenerator.inRightColumn(x, minAnchorX, maxAnchorX);
        }

        double top() {
            return y + minAnchorY;
        }

        double bottom() {
            return y + maxAnchorY;
        }

        double height() {
            return maxAnchorY - minAnchorY;
        }
    }

    /** {@code headingXml} placed as the story's first paragraph(s). */
    private static String withHeadingFirst(String storyXml, String headingXml) {
        if (headingXml.isEmpty()) {
            return storyXml;
        }
        int storyStart = storyXml.indexOf("<Story ");
        int firstParagraph = storyXml.indexOf("<ParagraphStyleRange", Math.max(storyStart, 0));
        if (firstParagraph < 0) {
            throw new IllegalStateException("Question story has no paragraphs to put its heading above");
        }
        int lineStart = storyXml.lastIndexOf('\n', firstParagraph) + 1;
        return storyXml.substring(0, lineStart) + headingXml + storyXml.substring(lineStart);
    }

    /** Moves a question's frame to another place on the page — e.g. into the other column. */
    private String rewriteFrameXY(String spreadXml, String parentStoryId, double newX, double newY) {
        Pattern framePattern = Pattern.compile(
                "(<TextFrame Self=\"[^\"]*\"[^>]*ParentStory=\"" + Pattern.quote(parentStoryId)
                        + "\"[^>]*ItemTransform=\"1 0 0 1 )([\\-0-9.]+) ([\\-0-9.]+)(\")");
        Matcher m = framePattern.matcher(spreadXml);
        if (!m.find()) {
            throw new IllegalStateException("TextFrame for story " + parentStoryId + " not found for X/Y rewrite");
        }
        return m.replaceFirst(Matcher.quoteReplacement(m.group(1)) + formatNumber(newX) + " " + formatNumber(newY)
                + Matcher.quoteReplacement(m.group(4)));
    }

    private String rewriteFrameY(String spreadXml, String parentStoryId, double newY) {
        Pattern framePattern = Pattern.compile(
                "(<TextFrame Self=\"[^\"]*\"[^>]*ParentStory=\"" + Pattern.quote(parentStoryId)
                        + "\"[^>]*ItemTransform=\"1 0 0 1 )([\\-0-9.]+) ([\\-0-9.]+)(\")");
        Matcher m = framePattern.matcher(spreadXml);
        if (!m.find()) {
            throw new IllegalStateException("TextFrame for story " + parentStoryId + " not found for Y rewrite");
        }
        return m.replaceFirst(Matcher.quoteReplacement(m.group(1)) + m.group(2) + " " + formatNumber(newY) + Matcher.quoteReplacement(m.group(4)));
    }

    // ==================== questions re-filled across pages ("As Per Excel") ====================

    /** One table row of a bilingual question: its real height, the blank padding above and below its
     * text, and the least height InDesign gives it. */
    public record RowMetric(double height, double topInset, double bottomInset, double minimumHeight) {
        /** The row's height with the padding above and below the text cut to at most {@code padding}:
         * the column width is unchanged, so the text wraps the same and only the padding is saved. */
        public double heightWith(double padding) {
            return Math.max(minimumHeight,
                    height - Math.max(0, topInset - padding) - Math.max(0, bottomInset - padding));
        }
    }

    /** What the donor's questions measure, for planning how many fit on a page. {@code rows}: each
     * question's table rows (bilingual papers only — empty for single-language ones). {@code twoColumns}:
     * a single-language paper laid out down the left column, then the right — {@code capacity} is then
     * one column's height. */
    public record Measure(Map<String, Double> heights, double capacity, double gap, boolean hasGroupHeadings,
                          Map<String, List<RowMetric>> rows, boolean twoColumns) {
        public Measure(Map<String, Double> heights, double capacity, double gap, boolean hasGroupHeadings) {
            this(heights, capacity, gap, hasGroupHeadings, Map.of(), false);
        }

        public Measure(Map<String, Double> heights, double capacity, double gap, boolean hasGroupHeadings,
                       Map<String, List<RowMetric>> rows) {
            this(heights, capacity, gap, hasGroupHeadings, rows, false);
        }

        /** The same measure with another page (or column) height. */
        public Measure withCapacity(double newCapacity) {
            return new Measure(heights, newCapacity, gap, hasGroupHeadings, rows, twoColumns);
        }

        public boolean bilingual() {
            return !rows.isEmpty();
        }

        /** The padding above/below question text the paper has now (the largest found). */
        public double padding() {
            return rows.values().stream().flatMap(List::stream)
                    .mapToDouble(r -> Math.max(r.topInset(), r.bottomInset())).max().orElse(0);
        }

        /** A question's height — with the padding cut to {@code padding} when given (bilingual). */
        public double height(String question, Double padding) {
            List<RowMetric> questionRows = rows.get(question);
            if (padding == null || questionRows == null) {
                return heights.get(question);
            }
            return questionRows.stream().mapToDouble(r -> r.heightWith(padding)).sum();
        }
    }

    /** Heights of every question of the donor as the reviewer left it, the room a page offers, and the
     * gap between stacked single-language boxes — read straight from the file, not estimated. */
    public Measure measure(byte[] donorBytes, int frontCoverPageCount, int contentPages) {
        try {
            Map<String, byte[]> files = unzip(donorBytes);
            IdmlPackageReader.requireOnePagePerSpread(files);
            List<SpreadInfo> sorted = allSpreadsSortedByY(files);
            if (frontCoverPageCount + contentPages > sorted.size()) {
                throw new IllegalStateException("Donor file has fewer pages than front covers + content pages expect");
            }
            List<PageContent> pages = sorted.subList(frontCoverPageCount, frontCoverPageCount + contentPages).stream()
                    .map(sp -> parsePageContent(sp, files)).toList();
            return layout(pages, files).measure();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the corrected IDML", e);
        }
    }

    /** {@code leftEdge}/{@code rightEdge}: where the two columns' boxes start (two-column papers). */
    private record Layout(Measure measure, double top, double leftEdge, double rightEdge) {
    }

    private Layout layout(List<PageContent> pages, Map<String, byte[]> files) {
        Map<String, Double> heights = new LinkedHashMap<>();
        Map<String, List<RowMetric>> rowMetrics = new LinkedHashMap<>();
        boolean headings = false;
        double capacity;
        double top = IdmlTemplateGenerator.PAGE_TY + IdmlTemplateGenerator.MARGIN_TOP;
        double gap = 0;
        boolean twoColumns = false;
        double leftEdge = IdmlTemplateGenerator.PAGE_TX + IdmlTemplateGenerator.MARGIN_LEFT;
        double rightEdge = Double.MAX_VALUE;
        boolean anyBilingual = pages.stream().anyMatch(PageContent::bilingual);
        if (anyBilingual) {
            capacity = IdmlPagePlanner.PAGE_CONTENT_HEIGHT;
            for (PageContent page : pages) {
                if (!page.bilingual()) {
                    continue;
                }
                twoColumns |= page.twoTables();
                for (BilingualParsed parsed : parseTables(page, files)) {
                    headings |= parsed.headingRowsBySlot().stream().anyMatch(h -> !h.isEmpty()) || !parsed.trailingHeadingRows().isEmpty();
                    capacity = Math.max(capacity, parsed.totalHeight());
                    parsed.rowIndicesByQuestion().forEach((qn, rows) -> {
                        heights.put(qn, rows.stream().mapToDouble(parsed::rowHeight).sum());
                        rowMetrics.put(qn, rows.stream().map(parsed::rowMetric).toList());
                    });
                }
            }
        } else {
            gap = IdmlTemplateGenerator.SINGLE_BOX_GAP;
            double limit = IdmlTemplateGenerator.PAGE_TY + IdmlTemplateGenerator.PAGE_HEIGHT - IdmlTemplateGenerator.MARGIN_BOTTOM;
            double minTop = Double.MAX_VALUE;
            for (PageContent page : pages) {
                SingleParsed parsed = parseSingle(page, files);
                for (String storyId : parsed.questionStoriesInOrder()) {
                    FrameBox box = parsed.boxByStory().get(storyId);
                    minTop = Math.min(minTop, box.top());
                    limit = Math.max(limit, box.bottom());
                    if (box.right()) {
                        twoColumns = true;
                        rightEdge = Math.min(rightEdge, box.left());
                    }
                    headings |= IdmlTemplateGenerator.GROUP_HEADING_PARAGRAPH.matcher(
                            new String(files.get("Stories/Story_" + storyId + ".xml"), StandardCharsets.UTF_8)).find();
                }
                parsed.storyByQuestion().forEach((qn, storyId) -> heights.put(qn, parsed.boxByStory().get(storyId).height()));
            }
            if (minTop != Double.MAX_VALUE) {
                top = minTop;
            }
            capacity = limit - top;
        }
        if (rightEdge == Double.MAX_VALUE) {
            rightEdge = IdmlTemplateGenerator.RIGHT_COLUMN_X;
        }
        return new Layout(new Measure(heights, capacity, gap, headings, rowMetrics, twoColumns), top, leftEdge, rightEdge);
    }

    /** A bilingual page's table, taken apart: its rows and cells by index, and which rows belong to
     * which question (heading rows are kept apart — they stay with their slot). */
    private record BilingualParsed(String storyPath, String storyXml, Map<Integer, String> rowTagByIndex,
                                    Map<String, String> cellBody, Map<String, String> cellAttrs,
                                    Map<String, List<Integer>> rowIndicesByQuestion,
                                    List<List<Integer>> headingRowsBySlot, List<Integer> trailingHeadingRows) {
        double rowHeight(int rowIndex) {
            String tag = rowTagByIndex.get(rowIndex);
            String single = attr(tag, "SingleRowHeight");
            String minimum = attr(tag, "MinimumHeight");
            return single != null ? Double.parseDouble(single) : minimum != null ? Double.parseDouble(minimum) : 0;
        }

        double totalHeight() {
            return rowTagByIndex.keySet().stream().mapToDouble(this::rowHeight).sum();
        }

        RowMetric rowMetric(int rowIndex) {
            String tag = rowTagByIndex.get(rowIndex);
            return new RowMetric(rowHeight(rowIndex), number(tag, "TextTopInset"), number(tag, "TextBottomInset"),
                    number(tag, "MinimumHeight"));
        }

        private static double number(String tag, String name) {
            String value = attr(tag, name);
            return value == null ? 0 : Double.parseDouble(value);
        }
    }

    private BilingualParsed parseBilingual(PageContent page, Map<String, byte[]> files) {
        return parseTables(page, files).get(0);
    }

    /** The page's tables, taken apart — left first. */
    private List<BilingualParsed> parseTables(PageContent page, Map<String, byte[]> files) {
        List<String> ids = page.tableStoryIds();
        if (ids.isEmpty()) {
            Matcher storyIdMatcher = Pattern.compile("ParentStory=\"([^\"]*)\"").matcher(page.spreadXml());
            if (!storyIdMatcher.find()) {
                throw new IllegalStateException("Table page spread has no TextFrame/ParentStory: " + page.spreadPath());
            }
            ids = List.of(storyIdMatcher.group(1));
        }
        List<BilingualParsed> tables = new ArrayList<>();
        for (String id : ids) {
            tables.add(parseTableStory("Stories/Story_" + id + ".xml", files));
        }
        return tables;
    }

    private BilingualParsed parseTableStory(String storyPath, Map<String, byte[]> files) {
        String storyXml = new String(files.get(storyPath), StandardCharsets.UTF_8);

        Map<Integer, String> rowTagByIndex = new TreeMap<>();
        Matcher rowMatcher = ROW_BLOCK.matcher(storyXml);
        while (rowMatcher.find()) {
            String name = attr(rowMatcher.group(1), "Name");
            if (name != null) {
                rowTagByIndex.put(Integer.parseInt(name), rowMatcher.group(1));
            }
        }
        Map<String, String> cellBody = new LinkedHashMap<>();
        Map<String, String> cellAttrs = new LinkedHashMap<>();
        Matcher cellMatcher = CELL_BLOCK.matcher(storyXml);
        while (cellMatcher.find()) {
            String name = attr(cellMatcher.group(1), "Name");
            if (name != null) {
                cellAttrs.put(name, cellMatcher.group(1));
                cellBody.put(name, cellMatcher.group(2));
            }
        }
        Map<String, List<Integer>> rowIndicesByQuestion = new LinkedHashMap<>();
        List<List<Integer>> headingRowsBySlot = new ArrayList<>();
        List<Integer> pendingHeadingRows = new ArrayList<>();
        String currentQuestion = null;
        for (Map.Entry<Integer, String> entry : col0BodiesByRow(storyXml).entrySet()) {
            if (IdmlTemplateGenerator.hasGroupHeading(entry.getValue())) {
                pendingHeadingRows.add(entry.getKey());
                continue;
            }
            if (isStemRow(entry.getValue())) {
                currentQuestion = questionNumberFrom(entry.getValue());
                rowIndicesByQuestion.put(currentQuestion, new ArrayList<>());
                headingRowsBySlot.add(pendingHeadingRows);
                pendingHeadingRows = new ArrayList<>();
            }
            if (currentQuestion != null) {
                rowIndicesByQuestion.get(currentQuestion).add(entry.getKey());
            }
        }
        return new BilingualParsed(storyPath, storyXml, rowTagByIndex, cellBody, cellAttrs, rowIndicesByQuestion,
                headingRowsBySlot, pendingHeadingRows);
    }

    /** A single-language page: each question's own text frame (whole element) and box, by story. */
    private record SingleParsed(Map<String, String> storyByQuestion, Map<String, String> frameXmlByStory,
                                 Map<String, FrameBox> boxByStory, List<String> questionStoriesInOrder) {
    }

    private SingleParsed parseSingle(PageContent page, Map<String, byte[]> files) {
        Map<String, String> storyByQuestion = new LinkedHashMap<>();
        Map<String, String> frameXmlByStory = new LinkedHashMap<>();
        Map<String, FrameBox> boxByStory = new LinkedHashMap<>();
        Matcher m = TEXT_FRAME_BLOCK.matcher(page.spreadXml());
        while (m.find()) {
            String storyId = m.group(2);
            byte[] storyBytes = files.get("Stories/Story_" + storyId + ".xml");
            if (storyBytes == null) {
                continue;
            }
            String qn = questionNumberFrom(IdmlTemplateGenerator.withoutGroupHeadings(new String(storyBytes, StandardCharsets.UTF_8)));
            if (qn != null) {
                storyByQuestion.put(qn, storyId);
                frameXmlByStory.put(storyId, m.group());
                boxByStory.put(storyId, FrameBox.of(Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)), m.group(5)));
            }
        }
        List<String> inOrder = page.questionNumbers().stream().map(storyByQuestion::get)
                .filter(java.util.Objects::nonNull).toList();
        return new SingleParsed(storyByQuestion, frameXmlByStory, boxByStory, inOrder);
    }

    /**
     * Builds every content page of an "As Per Excel" copy: the questions are in the sheet's order and
     * page {@code k} takes the next {@code pageSizes[k]} of them (sizes planned from the questions'
     * real heights, zero for pages left over). Each question moves whole — its rows, or its text frame
     * and story — so none is ever split. Reading is always from the original donor, writing to
     * {@code files}, so a page rebuilt earlier can't change what a later page takes from it.
     */
    private List<String> assembleCrossPage(JumblingRunCopy copy, List<PageContent> pages, int numberWidth,
                                            Map<String, byte[]> files) {
        Map<String, byte[]> originals = new LinkedHashMap<>(files);
        Layout layout = layout(pages, originals);
        if (layout.measure().hasGroupHeadings()) {
            throw new IllegalStateException("This paper has section/group headings, which \"As Per Excel\" can't place yet");
        }
        Map<String, Integer> pageOfQuestion = new LinkedHashMap<>();
        for (int i = 0; i < pages.size(); i++) {
            for (String qn : pages.get(i).questionNumbers()) {
                pageOfQuestion.put(qn, i);
            }
        }
        Map<Integer, List<BilingualParsed>> tables = new java.util.HashMap<>();
        Map<Integer, SingleParsed> single = new java.util.HashMap<>();
        List<String> droppedStories = new ArrayList<>();

        List<String> paths = new ArrayList<>();
        int cursor = 0;
        for (int index = 0; index < pages.size(); index++) {
            PageContent target = pages.get(index);
            int count = index < copy.getPageSizes().size() ? copy.getPageSizes().get(index) : 0;
            if (cursor + count > copy.getQuestionOrder().size()) {
                throw new IllegalStateException("Copy " + copy.getCopyIndex() + ": the page sizes don't match the question list");
            }
            List<String> targetOrder = copy.getQuestionOrder().subList(cursor, cursor + count);
            Map<String, String> newNumbers = new LinkedHashMap<>();
            Map<String, List<String>> optionOrderByQuestion = copy.getOptionOrder().isEmpty() ? null : new LinkedHashMap<>();
            for (int i = 0; i < count; i++) {
                newNumbers.put(targetOrder.get(i), number(cursor + i + 1, numberWidth));
                if (optionOrderByQuestion != null) {
                    List<String> order = splitCsv(copy.getOptionOrder().get(cursor + i));
                    if (!inLetterOrder(order)) {
                        // Only questions whose options really move are rewritten; the rest stay byte-for-byte.
                        optionOrderByQuestion.put(targetOrder.get(i), order);
                    }
                }
            }
            cursor += count;

            String where = "Copy " + copy.getCopyIndex() + ", page " + (index + 1);
            final int pageIndex = index;
            if (target.bilingual()) {
                java.util.function.Function<String, BilingualParsed> source = qn -> {
                    Integer page = pageOfQuestion.get(qn);
                    if (page == null || !pages.get(page).bilingual()) {
                        throw new IllegalStateException(where + ": question " + qn + " is not on a table page of the donor file");
                    }
                    return tables.computeIfAbsent(page, k -> parseTables(pages.get(k), originals)).stream()
                            .filter(t -> t.rowIndicesByQuestion().containsKey(qn)).findFirst()
                            .orElseThrow(() -> new IllegalStateException(where + ": question " + qn + " not found in the donor file"));
                };
                List<BilingualParsed> ownTables = tables.computeIfAbsent(pageIndex, k -> parseTables(target, originals));
                BilingualParsed own = ownTables.get(0);
                if (target.twoTables()) {
                    rebuildTwoTables(ownTables, source, targetOrder, newNumbers, optionOrderByQuestion, copy.getTightSpacing(),
                            layout.measure().capacity(), where, files);
                } else if (count == 0) {
                    // A page with nothing left: its table frame goes (a table can't be empty), with its story.
                    droppedStories.add(own.storyPath());
                    files.put(target.spreadPath(), TEXT_FRAME_BLOCK.matcher(target.spreadXml()).replaceAll("")
                            .getBytes(StandardCharsets.UTF_8));
                } else {
                    files.put(own.storyPath(), rebuildBilingualFrom(own, source, targetOrder, newNumbers,
                            optionOrderByQuestion, layout.measure().capacity(), copy.getTightSpacing(), where)
                            .getBytes(StandardCharsets.UTF_8));
                }
            } else {
                java.util.function.Function<String, SingleParsed> source = qn -> {
                    Integer page = pageOfQuestion.get(qn);
                    if (page == null || pages.get(page).bilingual()) {
                        throw new IllegalStateException(where + ": question " + qn + " is not on a single-language page of the donor file");
                    }
                    return single.computeIfAbsent(page, k -> parseSingle(pages.get(k), originals));
                };
                SingleParsed own = single.computeIfAbsent(pageIndex, k -> parseSingle(target, originals));
                rebuildSingleFrom(target, own, source, targetOrder, newNumbers, optionOrderByQuestion, originals, files,
                        layout, copy.getTightSpacing(), where);
            }
            paths.add(target.spreadPath());
        }
        dropStories(files, droppedStories);
        return paths;
    }

    /** A, B, C, … in order — the question keeps its options as they are. */
    private static boolean inLetterOrder(List<String> letters) {
        for (int i = 0; i < letters.size(); i++) {
            if (!letters.get(i).equalsIgnoreCase(String.valueOf((char) ('A' + i)))) {
                return false;
            }
        }
        return true;
    }

    /** Removes stories nothing shows any more — and their entries in the designmap. */
    private void dropStories(Map<String, byte[]> files, List<String> storyPaths) {
        if (storyPaths.isEmpty()) {
            return;
        }
        String designmap = new String(files.get("designmap.xml"), StandardCharsets.UTF_8);
        for (String path : storyPaths) {
            files.remove(path);
            designmap = designmap.replaceAll("[ \\t]*<idPkg:Story src=\"" + Pattern.quote(path) + "\"\\s*/>\\s*\\n?", "");
        }
        files.put("designmap.xml", designmap.getBytes(StandardCharsets.UTF_8));
    }

    /** One row going into a rebuilt table: from which table, which row, and whether it is a heading row
     * (headings stay with their slot on the page) or the question's own row ({@code question} set). */
    private record RowRef(BilingualParsed table, int row, String question) {
    }

    /**
     * Rebuilds a two-column single-language page — a one-column table down each side — with
     * {@code targetOrder}'s questions: down the left table as far as they fit, then down the right, by
     * their real row heights (at {@code padding} when the set was tightened). Each question's rows move
     * whole; a page's heading rows stay with their slot. A column left with no question keeps its table
     * with one blank row (a table can't be empty). Throws if the right column would overflow.
     */
    private void rebuildTwoTables(List<BilingualParsed> own, java.util.function.Function<String, BilingualParsed> source,
                                  List<String> targetOrder, Map<String, String> newNumbers,
                                  Map<String, List<String>> optionOrderByQuestion, Double padding, double capacity,
                                  String where, Map<String, byte[]> files) {
        // The page's slots in reading order — left table's, then right's — each with its heading rows.
        List<List<RowRef>> slotHeadings = new ArrayList<>();
        for (BilingualParsed table : own) {
            for (List<Integer> rows : table.headingRowsBySlot()) {
                slotHeadings.add(rows.stream().map(r -> new RowRef(table, r, null)).toList());
            }
        }
        List<RowRef> trailing = new ArrayList<>();
        own.forEach(t -> t.trailingHeadingRows().forEach(r -> trailing.add(new RowRef(t, r, null))));

        List<List<RowRef>> columns = List.of(new ArrayList<>(), new ArrayList<>());
        double[] used = {0, 0};
        int column = 0;
        int inColumn = 0;
        for (int slot = 0; slot < targetOrder.size(); slot++) {
            String qn = targetOrder.get(slot);
            BilingualParsed from = source.apply(qn);
            List<RowRef> rows = new ArrayList<>(slot < slotHeadings.size() ? slotHeadings.get(slot) : List.of());
            from.rowIndicesByQuestion().get(qn).forEach(r -> rows.add(new RowRef(from, r, qn)));
            if (slot == targetOrder.size() - 1) {
                rows.addAll(trailing);
            }
            double h = rows.stream().mapToDouble(r -> padding == null ? r.table().rowHeight(r.row())
                    : r.table().rowMetric(r.row()).heightWith(padding)).sum();
            if (column == 0 && inColumn > 0 && used[0] + h > capacity + 0.01) {
                column = 1;
                inColumn = 0;
            }
            if (used[column] + h > capacity + 1 && inColumn > 0) {
                throw new IllegalStateException(where + ": the questions placed here (" + String.join(", ", targetOrder)
                        + ") don't fit in its two columns — a question can't be split across pages.");
            }
            columns.get(column).addAll(rows);
            used[column] += h;
            inColumn++;
        }
        for (int side = 0; side < 2; side++) {
            BilingualParsed table = own.get(side);
            files.put(table.storyPath(), writeTable(table, columns.get(side), newNumbers, optionOrderByQuestion, padding)
                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    /** {@code table}'s story with its rows replaced by {@code rows} (renumbered, options reordered,
     * tightened) — or by one blank row when there are none. */
    private String writeTable(BilingualParsed table, List<RowRef> rows, Map<String, String> newNumbers,
                              Map<String, List<String>> optionOrderByQuestion, Double padding) {
        StringBuilder rowsXml = new StringBuilder();
        StringBuilder cellsXml = new StringBuilder();
        int newIndex = 0;
        for (RowRef ref : rows) {
            BilingualParsed from = ref.table();
            String rowAttrs = from.rowTagByIndex().get(ref.row()).replaceFirst("Name=\"[^\"]*\"", "Name=\"" + newIndex + "\"");
            if (padding != null) {
                rowAttrs = withAttr(tightened(rowAttrs, padding), "SingleRowHeight", from.rowMetric(ref.row()).heightWith(padding));
            }
            rowsXml.append("\t\t\t\t\t<Row ").append(rowAttrs).append("/>\n");
            for (String col : List.of("0", "1")) {
                String key = col + ":" + ref.row();
                String body = from.cellBody().get(key);
                String attrs = from.cellAttrs().get(key);
                if (body == null || attrs == null) {
                    continue;
                }
                if (ref.question() != null) {
                    body = renumberStem(body, newNumbers.get(ref.question()));
                    List<String> optOrder = optionOrderByQuestion == null ? null : optionOrderByQuestion.get(ref.question());
                    if (optOrder != null) {
                        body = reorderOptions(body, optOrder);
                    }
                }
                String newAttrs = attrs.replaceFirst("Name=\"[^\"]*\"", "Name=\"" + col + ":" + newIndex + "\"");
                if (padding != null) {
                    newAttrs = tightened(newAttrs, padding);
                }
                cellsXml.append("\t\t\t\t\t<Cell ").append(newAttrs).append(">").append(body).append("</Cell>\n");
            }
            newIndex++;
        }
        String storyXml = table.storyXml();
        Matcher tableMatcher = TABLE_TAG.matcher(storyXml);
        if (!tableMatcher.find()) {
            throw new IllegalStateException("No <Table> found in " + table.storyPath());
        }
        String tableId = tableMatcher.group(1);
        if (newIndex == 0) {
            // A column with nothing in it: one blank, nearly flat row.
            rowsXml.append("\t\t\t\t\t<Row Self=\"").append(tableId).append("BlankRow\" Name=\"0\" TextTopInset=\"0\" TextLeftInset=\"6\""
                    + " TextBottomInset=\"0\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" MinimumHeight=\"1\" SingleRowHeight=\"1\"/>\n");
            cellsXml.append("\t\t\t\t\t<Cell Self=\"").append(tableId).append("BlankCell\" Name=\"0:0\" RowSpan=\"1\" ColumnSpan=\"1\""
                    + " CellType=\"TextTypeCell\" TextTopInset=\"0\" TextLeftInset=\"6\" TextBottomInset=\"0\" TextRightInset=\"6\""
                    + " TopEdgeStrokeWeight=\"0\" BottomEdgeStrokeWeight=\"0\" LeftEdgeStrokeWeight=\"0\" RightEdgeStrokeWeight=\"0\""
                    + " ClipContentToTextCell=\"false\" AppliedCellStyle=\"CellStyle/$ID/[None]\" AppliedCellStylePriority=\"0\">"
                    + "<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\" PointSize=\"0.1\">"
                    + "<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" PointSize=\"0.1\"/>"
                    + "</ParagraphStyleRange></Cell>\n");
            newIndex = 1;
        }
        String newTableOpenTag = "<Table Self=\"" + tableId + "\"" + tableMatcher.group(2)
                + "BodyRowCount=\"" + newIndex + "\"" + tableMatcher.group(4) + ">";
        int tableEnd = storyXml.indexOf("</Table>");
        return storyXml.substring(0, tableMatcher.start()) + newTableOpenTag
                + "\n" + rowsXml + columnsXmlFrom(storyXml) + "\n" + cellsXml + storyXml.substring(tableEnd);
    }

    private String rebuildBilingualFrom(BilingualParsed own, java.util.function.Function<String, BilingualParsed> source,
                                         List<String> targetOrder, Map<String, String> newNumbers,
                                         Map<String, List<String>> optionOrderByQuestion, double capacity, Double padding,
                                         String where) {
        StringBuilder newRowsXml = new StringBuilder();
        StringBuilder newCellsXml = new StringBuilder();
        int newIndex = 0;
        double height = 0;
        for (String qn : targetOrder) {
            BilingualParsed from = source.apply(qn);
            List<Integer> questionRows = from.rowIndicesByQuestion().get(qn);
            if (questionRows == null) {
                throw new IllegalStateException(where + ": question " + qn + " not found in the donor file");
            }
            String newQn = newNumbers.get(qn);
            List<String> optOrder = optionOrderByQuestion == null ? null : optionOrderByQuestion.get(qn);
            for (int origRowIdx : questionRows) {
                String rowAttrs = from.rowTagByIndex().get(origRowIdx).replaceFirst("Name=\"[^\"]*\"", "Name=\"" + newIndex + "\"");
                if (padding == null) {
                    height += from.rowHeight(origRowIdx);
                } else {
                    // Tightened set: less padding above/below the text, and the row's recorded height to match.
                    double rowHeight = from.rowMetric(origRowIdx).heightWith(padding);
                    height += rowHeight;
                    rowAttrs = withAttr(tightened(rowAttrs, padding), "SingleRowHeight", rowHeight);
                }
                newRowsXml.append("\t\t\t\t\t<Row ").append(rowAttrs).append("/>\n");
                for (String col : List.of("0", "1")) {
                    String key = col + ":" + origRowIdx;
                    String body = from.cellBody().get(key);
                    String attrs = from.cellAttrs().get(key);
                    if (body == null || attrs == null) {
                        continue;
                    }
                    String newBody = renumberStem(body, newQn);
                    if (optOrder != null) {
                        newBody = reorderOptions(newBody, optOrder);
                    }
                    String newAttrs = attrs.replaceFirst("Name=\"[^\"]*\"", "Name=\"" + col + ":" + newIndex + "\"");
                    if (padding != null) {
                        newAttrs = tightened(newAttrs, padding);
                    }
                    newCellsXml.append("\t\t\t\t\t<Cell ").append(newAttrs).append(">").append(newBody).append("</Cell>\n");
                }
                newIndex++;
            }
        }
        if (height > capacity + 1) {
            throw new IllegalStateException(where + ": the questions placed here (" + String.join(", ", targetOrder)
                    + ") are about " + Math.round(height) + " pt tall but a page holds " + Math.round(capacity)
                    + " pt — a question can't be split across pages.");
        }

        String storyXml = own.storyXml();
        Matcher tableMatcher = TABLE_TAG.matcher(storyXml);
        if (!tableMatcher.find()) {
            throw new IllegalStateException("No <Table> found in bilingual story " + own.storyPath());
        }
        String newTableOpenTag = "<Table Self=\"" + tableMatcher.group(1) + "\"" + tableMatcher.group(2)
                + "BodyRowCount=\"" + newIndex + "\"" + tableMatcher.group(4) + ">";
        int tableEnd = storyXml.indexOf("</Table>");
        if (tableEnd < 0) {
            throw new IllegalStateException("No closing </Table> found in " + own.storyPath());
        }
        return storyXml.substring(0, tableMatcher.start()) + newTableOpenTag
                + "\n" + newRowsXml + columnsXmlFrom(storyXml) + "\n" + newCellsXml + storyXml.substring(tableEnd);
    }

    private void rebuildSingleFrom(PageContent target, SingleParsed own, java.util.function.Function<String, SingleParsed> source,
                                    List<String> targetOrder, Map<String, String> newNumbers,
                                    Map<String, List<String>> optionOrderByQuestion, Map<String, byte[]> originals,
                                    Map<String, byte[]> files, Layout layout, Double tightGap, String where) {
        double gap = tightGap != null ? tightGap : layout.measure().gap();
        double nextTop = layout.top();
        double limit = layout.top() + layout.measure().capacity();

        // Take this page's own question frames out of its spread, remembering where the first sat.
        String spread = target.spreadXml();
        java.util.Set<String> ownStories = new java.util.HashSet<>(own.questionStoriesInOrder());
        Matcher frames = TEXT_FRAME_BLOCK.matcher(spread);
        List<int[]> spans = new ArrayList<>();
        while (frames.find()) {
            if (ownStories.contains(frames.group(2))) {
                spans.add(new int[] {frames.start(), frames.end()});
            }
        }
        int insertAt = spans.isEmpty() ? spread.lastIndexOf("</Spread>") : spans.get(0)[0];
        StringBuilder newSpread = new StringBuilder(spread);
        for (int i = spans.size() - 1; i >= 0; i--) {
            newSpread.delete(spans.get(i)[0], spans.get(i)[1]);
        }

        StringBuilder placed = new StringBuilder();
        double used = nextTop;
        boolean inRight = false;
        int placedInColumn = 0;
        for (String qn : targetOrder) {
            SingleParsed from = source.apply(qn);
            String storyId = from.storyByQuestion().get(qn);
            if (storyId == null) {
                throw new IllegalStateException(where + ": question " + qn + " not found in the donor file");
            }
            FrameBox box = from.boxByStory().get(storyId);
            if (layout.measure().twoColumns()) {
                // Down the left column; once the next box would run past the bottom, down the right.
                if (!inRight && placedInColumn > 0 && nextTop + box.height() > limit + 0.01) {
                    inRight = true;
                    nextTop = layout.top();
                    placedInColumn = 0;
                }
                double x = (inRight ? layout.rightEdge() : layout.leftEdge()) - box.minAnchorX();
                placed.append(rewriteFrameXY(from.frameXmlByStory().get(storyId), storyId, x, nextTop - box.minAnchorY())).append("\n");
                placedInColumn++;
            } else {
                placed.append(rewriteFrameY(from.frameXmlByStory().get(storyId), storyId, nextTop - box.minAnchorY())).append("\n");
            }
            used = nextTop + box.height();
            nextTop = used + gap;

            String storyPath = "Stories/Story_" + storyId + ".xml";
            String storyXml = IdmlTemplateGenerator.withoutGroupHeadings(new String(originals.get(storyPath), StandardCharsets.UTF_8));
            storyXml = renumberStem(storyXml, newNumbers.get(qn));
            if (optionOrderByQuestion != null && optionOrderByQuestion.get(qn) != null) {
                storyXml = reorderOptions(storyXml, optionOrderByQuestion.get(qn));
            }
            files.put(storyPath, storyXml.getBytes(StandardCharsets.UTF_8));
        }
        if (used > limit + 1) {
            throw new IllegalStateException(where + ": the questions placed here (" + String.join(", ", targetOrder)
                    + ") are taller than a page — a question can't be split across pages.");
        }
        newSpread.insert(Math.min(insertAt, newSpread.length()), placed);
        files.put(target.spreadPath(), newSpread.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static final List<String> VERTICAL_INSETS = List.of("TextTopInset", "TextBottomInset", "TopInset", "BottomInset");

    /** The row's or cell's padding above and below its text cut to at most {@code padding}. */
    static String tightened(String attrs, double padding) {
        String result = attrs;
        for (String name : VERTICAL_INSETS) {
            Matcher m = Pattern.compile("\\b" + name + "=\"([\\-0-9.]+)\"").matcher(result);
            if (m.find() && Double.parseDouble(m.group(1)) > padding) {
                result = result.substring(0, m.start(1)) + formatNumber(padding) + result.substring(m.end(1));
            }
        }
        return result;
    }

    private static String withAttr(String attrs, String name, double value) {
        Matcher m = Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(attrs);
        return m.find() ? attrs.substring(0, m.start(1)) + formatNumber(value) + attrs.substring(m.end(1)) : attrs;
    }

    // ==================== shared text-level rewrite primitives ====================

    /** Rewrites the leading {@code "OLDNUM.\t"} prefix of the first stem-shaped Content run found
     * in the fragment to {@code "newQuestionNumber.\t"}, leaving everything else (including any
     * rich formatting after the tab) untouched. A no-op if no stem pattern is found — safe to call
     * on any fragment (a whole story, or a table cell body) regardless of what it actually contains. */
    static String renumberStem(String fragment, String newQuestionNumber) {
        return IdmlStemNumber.replace(fragment, newQuestionNumber);
    }

    /**
     * Reorders a question's options per {@code originalLetterOrderForNewSlots} — slot i is relabelled
     * with the i-th letter (A, B, C…) and holds the original option {@code originalLetterOrderForNewSlots.get(i)}.
     *
     * <p>An option is everything from its {@code "(X)\t"} run up to the next option: when a reviewer
     * formats part of an option in InDesign (one word in italics, an anchored image), InDesign
     * splits it across several character-style ranges, and every piece moves with its option,
     * formatting intact. Only the label text changes. A no-op if no option is found; throws if the
     * options can't be told apart safely, so a copy fails visibly rather than losing text.
     */
    static String reorderOptions(String fragment, List<String> originalLetterOrderForNewSlots) {
        Matcher first = OPTION_START.matcher(fragment);
        if (!first.find()) {
            return fragment;
        }
        String multiParagraph = reorderMultiParagraphOptions(fragment, first.start(), originalLetterOrderForNewSlots);
        if (multiParagraph != null) {
            return multiParagraph;
        }
        int[] region = optionsRegion(fragment, first.start());
        List<OptionToken> tokens = tokenize(fragment.substring(region[0], region[1]));

        List<OptionToken> prefix = new ArrayList<>();
        Map<String, List<OptionToken>> options = new LinkedHashMap<>();
        List<OptionToken> current = null;
        OptionToken separator = null;
        for (int i = 0; i < tokens.size(); i++) {
            OptionToken t = tokens.get(i);
            String letter = t.optionLetter();
            if (letter != null) {
                if (options.containsKey(letter)) {
                    throw new IllegalStateException("Option (" + letter + ") appears twice — options can't be reordered safely");
                }
                current = new ArrayList<>();
                options.put(letter, current);
                current.add(t);
            } else if (t.isBreak() && nextNonBreakStartsOption(tokens, i)) {
                if (current != null && separator == null) {
                    separator = t; // the line break between two options — rebuilt between the new ones
                }
                if (current == null) {
                    prefix.add(t);
                }
            } else if (current == null) {
                prefix.add(t);
            } else {
                current.add(t);
            }
        }
        // Line breaks after the last option's text close the paragraph — they stay at the end.
        List<OptionToken> suffix = new ArrayList<>();
        if (current != null) {
            while (current.size() > 1 && current.get(current.size() - 1).isBreak()) {
                suffix.add(0, current.remove(current.size() - 1));
            }
        }

        List<String> order = new ArrayList<>();
        for (String letter : originalLetterOrderForNewSlots) {
            String key = letter.toUpperCase(Locale.ROOT);
            if (options.containsKey(key) && !order.contains(key)) {
                order.add(key);
            }
        }
        for (String key : options.keySet()) {
            if (!order.contains(key)) {
                order.add(key); // never drop an option the new order doesn't mention
            }
        }

        List<OptionToken> rebuilt = new ArrayList<>(prefix);
        for (int slot = 0; slot < order.size(); slot++) {
            List<OptionToken> option = options.get(order.get(slot));
            if (slot > 0) {
                rebuilt.add(separator != null ? separator : OptionToken.lineBreak(option.get(0).style()));
            }
            rebuilt.add(option.get(0).relabelled((char) ('A' + slot)));
            rebuilt.addAll(option.subList(1, option.size()));
        }
        rebuilt.addAll(suffix);
        return fragment.substring(0, region[0]) + render(rebuilt) + fragment.substring(region[1]);
    }

    private static final Pattern OPTION_START = Pattern.compile("<Content>\\(([A-Za-z])\\)\\t", Pattern.DOTALL);
    private static final Pattern CSR_OPEN = Pattern.compile("<CharacterStyleRange\\b[^>]*>");
    private static final Pattern PSR_BLOCK = Pattern.compile("<ParagraphStyleRange\\b[^>]*>.*?</ParagraphStyleRange>", Pattern.DOTALL);

    /** When each option sits in its own {@code <ParagraphStyleRange>} (for per-option bilingual alignment),
     * reorders those paragraph blocks directly and relabels their {@code (X)\t} prefixes; returns null
     * when all options share one {@code <ParagraphStyleRange>}. */
    private static String reorderMultiParagraphOptions(String fragment, int firstOptionStart,
                                                       List<String> originalLetterOrderForNewSlots) {
        int psrStart = fragment.lastIndexOf("<ParagraphStyleRange", firstOptionStart);
        int psrEnd = psrStart < 0 ? -1 : fragment.indexOf("</ParagraphStyleRange>", firstOptionStart);
        if (psrStart < 0 || psrEnd < 0) {
            return null;
        }
        Matcher nextOpt = OPTION_START.matcher(fragment);
        if (!nextOpt.find(psrEnd)) {
            return null;
        }
        Matcher blocks = PSR_BLOCK.matcher(fragment);
        Map<String, String> byLetter = new LinkedHashMap<>();
        int regionStart = -1;
        int regionEnd = -1;
        while (blocks.find(regionEnd < 0 ? psrStart : regionEnd)) {
            String block = blocks.group();
            Matcher opt = OPTION_START.matcher(block);
            if (!opt.find()) {
                if (regionStart >= 0) {
                    break;
                }
                continue;
            }
            if (regionStart < 0) {
                regionStart = blocks.start();
            }
            regionEnd = blocks.end();
            String letter = opt.group(1).toUpperCase(Locale.ROOT);
            if (byLetter.containsKey(letter)) {
                throw new IllegalStateException("Option (" + letter + ") appears twice — options can't be reordered safely");
            }
            byLetter.put(letter, block);
        }
        if (byLetter.size() <= 1) {
            return null;
        }
        List<String> order = new ArrayList<>();
        for (String letter : originalLetterOrderForNewSlots) {
            String key = letter.toUpperCase(Locale.ROOT);
            if (byLetter.containsKey(key) && !order.contains(key)) {
                order.add(key);
            }
        }
        for (String key : byLetter.keySet()) {
            if (!order.contains(key)) {
                order.add(key);
            }
        }
        StringBuilder rebuilt = new StringBuilder();
        for (int slot = 0; slot < order.size(); slot++) {
            if (slot > 0) {
                rebuilt.append("\n\t\t\t");
            }
            String block = byLetter.get(order.get(slot));
            char newLabel = (char) ('A' + slot);
            rebuilt.append(OPTION_START.matcher(block).replaceFirst(
                    Matcher.quoteReplacement("<Content>(" + newLabel + ")\t")));
        }
        return fragment.substring(0, regionStart) + rebuilt + fragment.substring(regionEnd);
    }

    /** One piece of an options paragraph, with the character style it sits in ({@code style} is the
     * opening {@code <CharacterStyleRange …>} tag plus its {@code <Properties>} block; empty when the
     * piece isn't wrapped in one). {@code xml} is the piece itself: a Content run, a line break, or
     * any other element (an anchored image, …). */
    private record OptionToken(String style, String xml) {
        static OptionToken lineBreak(String style) {
            return new OptionToken(style, "<Br />");
        }

        boolean isBreak() {
            return xml.startsWith("<Br");
        }

        String optionLetter() {
            Matcher m = OPTION_START.matcher(xml);
            return m.lookingAt() ? m.group(1).toUpperCase(Locale.ROOT) : null;
        }

        OptionToken relabelled(char label) {
            return new OptionToken(style, "<Content>(" + label + ")\t" + xml.substring(xml.indexOf('\t') + 1));
        }
    }

    /** The span holding the options: from the character-style range the first option starts in to
     * the end of its paragraph's last range — or, for unwrapped content, the run of Content/Br. */
    private static int[] optionsRegion(String fragment, int firstOptionStart) {
        int csrStart = fragment.lastIndexOf("<CharacterStyleRange", firstOptionStart);
        int csrEnd = csrStart < 0 ? -1 : fragment.indexOf("</CharacterStyleRange>", csrStart);
        if (csrStart >= 0 && csrEnd > firstOptionStart) {
            int paragraphEnd = fragment.indexOf("</ParagraphStyleRange>", firstOptionStart);
            int limit = paragraphEnd < 0 ? fragment.length() : paragraphEnd;
            int end = fragment.lastIndexOf("</CharacterStyleRange>", limit);
            return new int[] {csrStart, end + "</CharacterStyleRange>".length()};
        }
        Matcher m = Pattern.compile("\\G\\s*(<Content>.*?</Content>|<Br\\s*/>)", Pattern.DOTALL).matcher(fragment);
        int end = firstOptionStart;
        int at = firstOptionStart;
        while (m.find(at) && m.start() == at) {
            if (m.group(1).startsWith("<Content")) {
                end = m.end();
            }
            at = m.end();
        }
        return new int[] {firstOptionStart, end};
    }

    private static List<OptionToken> tokenize(String region) {
        List<OptionToken> tokens = new ArrayList<>();
        String style = "";
        int i = 0;
        while (i < region.length()) {
            if (Character.isWhitespace(region.charAt(i))) {
                i++;
                continue;
            }
            if (region.startsWith("<CharacterStyleRange", i)) {
                Matcher open = CSR_OPEN.matcher(region);
                open.find(i);
                style = open.group();
                i = open.end();
                int ws = i;
                while (ws < region.length() && Character.isWhitespace(region.charAt(ws))) {
                    ws++;
                }
                if (region.startsWith("<Properties>", ws)) {
                    int close = region.indexOf("</Properties>", ws) + "</Properties>".length();
                    style += region.substring(ws, close);
                    i = close;
                }
            } else if (region.startsWith("</CharacterStyleRange>", i)) {
                style = "";
                i += "</CharacterStyleRange>".length();
            } else if (region.startsWith("<Content>", i)) {
                int close = region.indexOf("</Content>", i) + "</Content>".length();
                tokens.add(new OptionToken(style, region.substring(i, close)));
                i = close;
            } else if (region.startsWith("<", i)) {
                int close = elementEnd(region, i);
                tokens.add(new OptionToken(style, region.substring(i, close)));
                i = close;
            } else {
                throw new IllegalStateException("Unexpected text in an options paragraph — options can't be reordered safely");
            }
        }
        return tokens;
    }

    /** End of the element starting at {@code start} — self-closing, or up to its matching close tag. */
    private static int elementEnd(String xml, int start) {
        int tagEnd = xml.indexOf('>', start);
        if (xml.charAt(tagEnd - 1) == '/') {
            return tagEnd + 1;
        }
        Matcher nameMatcher = Pattern.compile("<([A-Za-z:]+)").matcher(xml);
        nameMatcher.find(start);
        String name = nameMatcher.group(1);
        Matcher tags = Pattern.compile("<(/?)" + Pattern.quote(name) + "\\b[^>]*?(/?)>").matcher(xml);
        int depth = 0;
        int at = start;
        while (tags.find(at)) {
            if (tags.group(1).isEmpty() && tags.group(2).isEmpty()) {
                depth++;
            } else if (!tags.group(1).isEmpty()) {
                depth--;
                if (depth == 0) {
                    return tags.end();
                }
            }
            at = tags.end();
        }
        throw new IllegalStateException("Unclosed <" + name + "> in an options paragraph");
    }

    private static boolean nextNonBreakStartsOption(List<OptionToken> tokens, int from) {
        for (int i = from + 1; i < tokens.size(); i++) {
            if (!tokens.get(i).isBreak()) {
                return tokens.get(i).optionLetter() != null;
            }
        }
        return false;
    }

    /** Writes pieces back, regrouping neighbours that share a character style into one range. */
    private static String render(List<OptionToken> tokens) {
        StringBuilder out = new StringBuilder();
        String open = null;
        for (OptionToken t : tokens) {
            if (open != null && !open.equals(t.style())) {
                if (!open.isEmpty()) {
                    out.append("\n\t\t\t\t\t\t\t</CharacterStyleRange>");
                }
                open = null;
            }
            if (open == null) {
                open = t.style();
                if (!open.isEmpty()) {
                    out.append(out.length() == 0 ? "" : "\n\t\t\t\t\t\t\t").append(open);
                }
            }
            out.append(out.length() == 0 ? "" : "\n\t\t\t\t\t\t\t\t").append(t.xml());
        }
        if (open != null && !open.isEmpty()) {
            out.append("\n\t\t\t\t\t\t\t</CharacterStyleRange>");
        }
        return out.toString();
    }

    private static String number(int value, int width) {
        String digits = Integer.toString(value);
        return digits.length() >= width ? digits : "0".repeat(width - digits.length()) + digits;
    }

    // ==================== final renumbering pass ====================

    private void renumberSpreads(List<String> orderedPaths, Map<String, byte[]> files) {
        int totalPages = orderedPaths.size();
        for (int i = 0; i < totalPages; i++) {
            String path = orderedPaths.get(i);
            String xml = new String(files.get(path), StandardCharsets.UTF_8);
            double newY = i * (IdmlTemplateGenerator.PAGE_HEIGHT + IdmlTemplateGenerator.SPREAD_Y_GAP);
            xml = SPREAD_Y.matcher(xml).replaceFirst("ItemTransform=\"1 0 0 1 0 " + formatNumber(newY) + "\"");
            xml = rewritePageNameAndDescriptor(xml, i + 1, totalPages > 1);
            files.put(path, xml.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String rewritePageNameAndDescriptor(String spreadXml, int pageNumber, boolean multiPage) {
        Matcher pageMatcher = PAGE_TAG.matcher(spreadXml);
        if (!pageMatcher.find()) {
            return spreadXml;
        }
        String rewritten = spreadXml.substring(0, pageMatcher.start(2)) + pageNumber + spreadXml.substring(pageMatcher.end(2));

        // Descriptor's page-number ListItems: 2 entries if the final document has >1 page, else 1.
        Matcher descMatcher = Pattern.compile("<Descriptor type=\"list\">(.*?)</Descriptor>", Pattern.DOTALL).matcher(rewritten);
        if (!descMatcher.find()) {
            return rewritten;
        }
        String body = descMatcher.group(1);
        Matcher longMatcher = DESCRIPTOR_LONG.matcher(body);
        StringBuilder replaced = new StringBuilder();
        int count = 0;
        while (longMatcher.find()) {
            longMatcher.appendReplacement(replaced, Matcher.quoteReplacement(longMatcher.group(1) + pageNumber + longMatcher.group(2)));
            count++;
        }
        longMatcher.appendTail(replaced);
        String newBody = replaced.toString();

        int longEntriesPresent = count;
        int longEntriesWanted = multiPage ? 2 : 1;
        if (longEntriesPresent != longEntriesWanted) {
            // Structural mismatch vs. what the donor actually has — leave as-is rather than guess
            // at a Descriptor shape we haven't verified; page numbering itself is still correct.
            return rewritten.substring(0, descMatcher.start(1)) + body + rewritten.substring(descMatcher.end(1));
        }
        return rewritten.substring(0, descMatcher.start(1)) + newBody + rewritten.substring(descMatcher.end(1));
    }

    private void rewriteDesignmapSpreadOrder(Map<String, byte[]> files, List<String> orderedPaths) {
        String dm = new String(files.get("designmap.xml"), StandardCharsets.UTF_8);
        dm = dm.replaceAll("\\t?<idPkg:Spread src=\"Spreads/Spread_[^\"]*\"\\s*/>\\r?\\n?", "");
        StringBuilder regs = new StringBuilder();
        for (String path : orderedPaths) {
            regs.append("\t<idPkg:Spread src=\"").append(path).append("\" />\n");
        }
        if (regs.length() > 0) {
            regs.setLength(regs.length() - 1);
        }
        Matcher masterMatcher = Pattern.compile("<idPkg:MasterSpread src=\"[^\"]*\"\\s*/>").matcher(dm);
        if (masterMatcher.find()) {
            dm = dm.substring(0, masterMatcher.end()) + "\n" + regs + dm.substring(masterMatcher.end());
        }
        files.put("designmap.xml", dm.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Ensures an already-assembled IDML file carries the latest series-adapted front and back
     * cover pages — replacing spare/cover/rough-work outer pages in place (never overwriting a
     * question content page, and keeping empty page 2 / rough-work page 31 intact).
     */
    public byte[] applyCoverPages(byte[] idmlBytes, String series, String header, String footer, int copyIndex,
                                  CoverPageDesignService.ResolvedCoverPages baseCoverPages) {
        if (baseCoverPages == null || !baseCoverPages.hasAny()) {
            return idmlBytes;
        }
        try {
            Map<String, byte[]> files = unzip(idmlBytes);
            List<SpreadInfo> sortedSpreads = allSpreadsSortedByY(files);
            if (sortedSpreads.isEmpty()) {
                return idmlBytes;
            }
            String effectiveSeries = resolveCopySeries(series, copyIndex, baseCoverPages.design().availableSeries());
            CoverPageDesign adapted = baseCoverPages.design().forSeries(effectiveSeries, header, footer);
            CoverPageDesignService.ResolvedCoverPages adaptedResolved =
                    new CoverPageDesignService.ResolvedCoverPages(baseCoverPages.includeFront(), baseCoverPages.includeBack(), adapted);
            List<CoverPageItem> frontCoverItems = adaptedResolved.frontPageItems();
            List<CoverPageItem> backCoverItems = adaptedResolved.backPageItems();

            String donorLayer = extractAttrFromSpreads(sortedSpreads, "ItemLayer=\"([^\"]*)\"", "uba");
            String donorMaster = extractAttrFromSpreads(sortedSpreads, "AppliedMaster=\"([^\"]*)\"", "ubb");
            String donorAltLayout = extractAttrFromSpreads(sortedSpreads, "AppliedAlternateLayout=\"([^\"]*)\"", "ub5");

            int[] coverIdCounter = {0};
            java.util.function.Function<String, String> nextCoverId = prefix -> {
                String candidate;
                do {
                    candidate = prefix + String.format("%05x", ++coverIdCounter[0]);
                } while (files.containsKey("Stories/Story_" + candidate + ".xml")
                        || files.containsKey("Spreads/Spread_" + candidate + ".xml"));
                return candidate;
            };

            List<String> finalSequence = new ArrayList<>();
            List<String> removedSpreadPaths = new ArrayList<>();
            List<String> removedStoryIds = new ArrayList<>();
            List<String> addedStoryIds = new ArrayList<>();

            int startIdx = 0;
            int endIdx = sortedSpreads.size();

            if (!frontCoverItems.isEmpty()) {
                int replacedFront = 0;
                while (replacedFront < frontCoverItems.size() && startIdx < endIdx
                        && isCoverOrSpareSpread(sortedSpreads.get(startIdx), files)) {
                    SpreadInfo s = sortedSpreads.get(startIdx);
                    removedSpreadPaths.add(s.path());
                    collectCoverStoryIds(s.xml(), removedStoryIds);
                    startIdx++;
                    replacedFront++;
                }
                TreeMap<String, byte[]> newStories = new TreeMap<>();
                List<String> frontBlobs = IdmlCoverPageBuilder.buildPagesFrames(
                        frontCoverItems, adapted.bilingual(), adapted.series(),
                        nextCoverId, newStories, addedStoryIds);
                newStories.forEach(files::put);
                for (String framesXml : frontBlobs) {
                    if (!"uba".equals(donorLayer)) {
                        framesXml = framesXml.replace("ItemLayer=\"uba\"", "ItemLayer=\"" + donorLayer + "\"");
                    }
                    String spreadId = nextCoverId.apply("cvrs");
                    String pageId = nextCoverId.apply("cvrp");
                    String spreadPath = "Spreads/Spread_" + spreadId + ".xml";
                    files.put(spreadPath, IdmlTemplateGenerator.spreadXml(
                            spreadId, pageId, "1", framesXml, 0, 1, true, donorMaster, donorAltLayout)
                            .getBytes(StandardCharsets.UTF_8));
                    finalSequence.add(spreadPath);
                }
            }

            if (!backCoverItems.isEmpty()) {
                int replacedBack = 0;
                while (replacedBack < backCoverItems.size() && endIdx > startIdx
                        && isCoverOrSpareSpread(sortedSpreads.get(endIdx - 1), files)) {
                    SpreadInfo s = sortedSpreads.get(endIdx - 1);
                    removedSpreadPaths.add(s.path());
                    collectCoverStoryIds(s.xml(), removedStoryIds);
                    endIdx--;
                    replacedBack++;
                }
            }

            for (int i = startIdx; i < endIdx; i++) {
                finalSequence.add(sortedSpreads.get(i).path());
            }

            if (!backCoverItems.isEmpty()) {
                TreeMap<String, byte[]> newStories = new TreeMap<>();
                List<String> backBlobs = IdmlCoverPageBuilder.buildPagesFrames(
                        backCoverItems, adapted.bilingual(), adapted.series(),
                        nextCoverId, newStories, addedStoryIds);
                newStories.forEach(files::put);
                for (String framesXml : backBlobs) {
                    if (!"uba".equals(donorLayer)) {
                        framesXml = framesXml.replace("ItemLayer=\"uba\"", "ItemLayer=\"" + donorLayer + "\"");
                    }
                    String spreadId = nextCoverId.apply("cvrs");
                    String pageId = nextCoverId.apply("cvrp");
                    String spreadPath = "Spreads/Spread_" + spreadId + ".xml";
                    files.put(spreadPath, IdmlTemplateGenerator.spreadXml(
                            spreadId, pageId, "1", framesXml, 0, 1, true, donorMaster, donorAltLayout)
                            .getBytes(StandardCharsets.UTF_8));
                    finalSequence.add(spreadPath);
                }
            }

            removedSpreadPaths.forEach(files::remove);
            removeOldCoverStories(files, removedStoryIds);
            renumberSpreads(finalSequence, files);
            rewriteDesignmapSpreadOrder(files, finalSequence);
            if (!addedStoryIds.isEmpty()) {
                registerNewStoriesInDesignmap(files, addedStoryIds);
            }
            updateDesignmapSection(files, finalSequence);

            return writeIdmlZip(files);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to apply cover pages to IDML copy", e);
        }
    }

    private static boolean isCoverOrSpareSpread(SpreadInfo spread, Map<String, byte[]> files) {
        Matcher frameMatcher = Pattern.compile("<TextFrame [^>]*ParentStory=\"([^\"]*)\"").matcher(spread.xml());
        while (frameMatcher.find()) {
            String storyId = frameMatcher.group(1);
            if (storyId.startsWith("cvr")) {
                continue;
            }
            byte[] storyBytes = files.get("Stories/Story_" + storyId + ".xml");
            if (storyBytes == null) {
                continue;
            }
            String storyXml = new String(storyBytes, StandardCharsets.UTF_8);
            if (storyXml.contains("<Table ")) {
                return false;
            }
            String qn = IdmlStemNumber.find(IdmlTemplateGenerator.withoutGroupHeadings(storyXml));
            if (qn != null) {
                return false;
            }
        }
        return true;
    }

    private static void collectCoverStoryIds(String spreadXml, List<String> out) {
        Matcher frameMatcher = Pattern.compile("<TextFrame [^>]*ParentStory=\"(cvr[^\"]*)\"").matcher(spreadXml);
        while (frameMatcher.find()) {
            out.add(frameMatcher.group(1));
        }
    }

    private static void removeOldCoverStories(Map<String, byte[]> files, List<String> oldStoryIds) {
        if (oldStoryIds.isEmpty()) {
            return;
        }
        for (String sid : oldStoryIds) {
            files.remove("Stories/Story_" + sid + ".xml");
        }
        String dm = new String(files.get("designmap.xml"), StandardCharsets.UTF_8);
        for (String sid : oldStoryIds) {
            dm = dm.replaceAll("\\t?<idPkg:Story src=\"Stories/Story_" + Pattern.quote(sid) + "\\.xml\"\\s*/>\\r?\\n?", "");
        }
        Matcher storyListMatcher = Pattern.compile("StoryList=\"([^\"]*)\"").matcher(dm);
        if (storyListMatcher.find()) {
            java.util.Set<String> drop = new java.util.HashSet<>(oldStoryIds);
            String cleaned = java.util.Arrays.stream(storyListMatcher.group(1).trim().split("\\s+"))
                    .filter(s -> !s.isBlank() && !drop.contains(s))
                    .collect(java.util.stream.Collectors.joining(" "));
            dm = dm.substring(0, storyListMatcher.start(1)) + cleaned + dm.substring(storyListMatcher.end(1));
        }
        files.put("designmap.xml", dm.getBytes(StandardCharsets.UTF_8));
    }

    private static String resolveCopySeries(String requestedSeries, int copyIndex, List<String> availableSeries) {
        if (requestedSeries != null && !requestedSeries.isBlank()) {
            return requestedSeries.trim().toUpperCase();
        }
        List<String> list = (availableSeries == null || availableSeries.isEmpty())
                ? List.of("A", "B", "C", "D")
                : availableSeries;
        if (copyIndex >= 1 && copyIndex <= list.size()) {
            return list.get(copyIndex - 1);
        }
        return list.get(0);
    }

    private static String extractAttrFromSpreads(List<SpreadInfo> spreads, String regex, String fallback) {
        Pattern p = Pattern.compile(regex);
        for (SpreadInfo s : spreads) {
            Matcher m = p.matcher(s.xml());
            if (m.find() && !m.group(1).isBlank()) {
                return m.group(1);
            }
        }
        return fallback;
    }

    private static void registerNewStoriesInDesignmap(Map<String, byte[]> files, List<String> newStoryIds) {
        String dm = new String(files.get("designmap.xml"), StandardCharsets.UTF_8);
        StringBuilder storyRegs = new StringBuilder();
        for (String sid : newStoryIds) {
            storyRegs.append("\t<idPkg:Story src=\"Stories/Story_").append(sid).append(".xml\" />\n");
        }
        Matcher storyTag = Pattern.compile("(<idPkg:Story src=\"[^\"]*\"\\s*/>)").matcher(dm);
        int insertAt = -1;
        while (storyTag.find()) {
            insertAt = storyTag.end();
        }
        if (insertAt >= 0) {
            dm = dm.substring(0, insertAt) + "\n" + storyRegs.toString().stripTrailing() + dm.substring(insertAt);
        } else {
            Matcher spreadTag = Pattern.compile("(<idPkg:Spread src=\"[^\"]*\"\\s*/>)").matcher(dm);
            int spreadEnd = -1;
            while (spreadTag.find()) {
                spreadEnd = spreadTag.end();
            }
            if (spreadEnd >= 0) {
                dm = dm.substring(0, spreadEnd) + "\n" + storyRegs.toString().stripTrailing() + dm.substring(spreadEnd);
            }
        }
        Matcher storyListMatcher = Pattern.compile("StoryList=\"([^\"]*)\"").matcher(dm);
        if (storyListMatcher.find()) {
            String updated = storyListMatcher.group(1).trim() + " " + String.join(" ", newStoryIds);
            dm = dm.substring(0, storyListMatcher.start(1)) + updated + dm.substring(storyListMatcher.end(1));
        }
        files.put("designmap.xml", dm.getBytes(StandardCharsets.UTF_8));
    }

    private static void updateDesignmapSection(Map<String, byte[]> files, List<String> finalSequence) {
        if (finalSequence.isEmpty()) {
            return;
        }
        String firstSpreadXml = new String(files.get(finalSequence.get(0)), StandardCharsets.UTF_8);
        Matcher pageMatcher = PAGE_TAG.matcher(firstSpreadXml);
        String firstPageId = pageMatcher.find() ? pageMatcher.group(1) : null;
        int totalPages = finalSequence.size();

        String dm = new String(files.get("designmap.xml"), StandardCharsets.UTF_8);
        Matcher sectionMatcher = Pattern.compile("<Section Self=\"[^\"]*\"[^>]*/?>").matcher(dm);
        if (sectionMatcher.find()) {
            String oldSection = sectionMatcher.group(0);
            String newSection = oldSection
                    .replaceAll("Length=\"\\d+\"", "Length=\"" + totalPages + "\"")
                    .replaceAll("AlternateLayoutLength=\"\\d+\"", "AlternateLayoutLength=\"" + totalPages + "\"");
            if (firstPageId != null) {
                newSection = newSection.replaceAll("PageStart=\"[^\"]*\"", Matcher.quoteReplacement("PageStart=\"" + firstPageId + "\""));
            }
            dm = dm.substring(0, sectionMatcher.start()) + newSection + dm.substring(sectionMatcher.end());
            files.put("designmap.xml", dm.getBytes(StandardCharsets.UTF_8));
        }
    }

    // ==================== plumbing ====================

    private static String attr(String tagAttrs, String name) {
        Matcher matcher = Pattern.compile(Pattern.quote(name) + "=\"([^\"]*)\"").matcher(tagAttrs);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static List<String> splitCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return List.of(csv.split(","));
    }


    private static String formatNumber(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        return files;
    }

    private static byte[] writeIdmlZip(Map<String, byte[]> files) throws IOException {
        TreeMap<String, byte[]> ordered = new TreeMap<>(files);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            byte[] mimetype = ordered.remove("mimetype");
            ZipEntry mimeEntry = new ZipEntry("mimetype");
            mimeEntry.setMethod(ZipEntry.STORED);
            mimeEntry.setSize(mimetype.length);
            CRC32 crc = new CRC32();
            crc.update(mimetype);
            mimeEntry.setCrc(crc.getValue());
            zos.putNextEntry(mimeEntry);
            zos.write(mimetype);
            zos.closeEntry();

            for (var entry : ordered.entrySet()) {
                ZipEntry ze = new ZipEntry(entry.getKey());
                ze.setMethod(ZipEntry.DEFLATED);
                zos.putNextEntry(ze);
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
