package com.qpaperqc.backend.application.idml;

import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Reads back an IDML file a human has corrected in InDesign — the reverse of {@link
 * IdmlTemplateGenerator}. Recovers structure by the same markers the generator itself writes
 * (question number embedded in stem text, paragraph styles classifying stem/options rows, the
 * placeholder Rectangle's shape for image detection), never by page/row position — which is what
 * makes this robust to a human adding cover pages or reordering nothing (question order itself is
 * still assumed unchanged; see {@code IdmlImportService}'s question-number-set validation).
 */
@Component
public class IdmlPackageReader {

    private static final Pattern ROW_TAG = Pattern.compile("<Row [^>]*/>");
    private static final Pattern CELL_TAG = Pattern.compile(
            "<Cell [^>]*Name=\"([^\"]*)\"[^>]*>(.*?)</Cell>", Pattern.DOTALL);
    private static final Pattern TEXT_FRAME_TAG = Pattern.compile(
            "<TextFrame [^>]*?ParentStory=\"([^\"]*)\"[^>]*>(.*?)</TextFrame>", Pattern.DOTALL);
    private static final Pattern PATH_POINT_ANCHOR = Pattern.compile("Anchor=\"[^\"]*? ([\\d.-]+)\"");
    /** Any section — InDesign may renumber the template's section on save, and page-numbering
     * sections a typesetter adds are further Section elements. */
    private static final Pattern SECTION_TAG = Pattern.compile("<Section Self=\"[^\"]*\"[^>]*/?>");
    private static final Pattern PAGE_ELEMENT = Pattern.compile("<Page Self=\"");
    private static final Pattern STORY_SELF = Pattern.compile("<Story Self=\"([^\"]*)\"");
    private static final Pattern IMAGE_TAG = Pattern.compile("<Image [^>]*>.*?</Image>", Pattern.DOTALL);
    private static final Pattern LINK_TAG = Pattern.compile("<Link [^>]*/>");
    private static final Pattern CONTENTS_CDATA = Pattern.compile("<Contents><!\\[CDATA\\[(.*?)]]></Contents>", Pattern.DOTALL);
    private static final Pattern QPAPERQC_META_TAG = Pattern.compile(
            "<XMLElement Self=\"[^\"]*\" MarkupTag=\"XMLTag/QPaperQCMeta\">(.*?)</XMLElement>", Pattern.DOTALL);
    private static final Pattern XML_ATTRIBUTE_TAG = Pattern.compile(
            "<XMLAttribute [^>]*Name=\"([^\"]*)\"[^>]*Value=\"([^\"]*)\"[^>]*/>");

    public record ParsedQuestion(
            String questionNumber,
            double renderedHeightPoints,
            boolean hasRealImage,
            byte[] embeddedImageBytes,
            String embeddedImageExtension,
            boolean imagePlacedButNotEmbedded,
            String linkedFilename
    ) {
        /** Returns a copy with the embedded image bytes/extension resolved from a separately
         * uploaded linked-image file, and the "not embedded" flag cleared. Used when the human
         * uploads linked image files alongside the IDML instead of embedding them beforehand. */
        public ParsedQuestion withResolvedImage(byte[] bytes, String extension) {
            return new ParsedQuestion(questionNumber, renderedHeightPoints, hasRealImage,
                    bytes, extension, false, linkedFilename);
        }
    }

    /** The QPaperQCMeta provenance block, if present — absent (null) means the file predates this
     * feature or didn't come from this system at all; {@code IdmlImportService} treats that as a
     * hard rejection, same as a signature mismatch. */
    public record ProvenanceMeta(String manuscriptId, String manuscriptName, String generatedAt, String signature) {
    }

    /**
     * One page of the file that holds questions: {@code pageIndex} is its place among all the file's
     * pages (0 = first, covers included), {@code questionNumbers} top to bottom, {@code filledHeight}
     * the points its questions take (table rows, or first box top to last box bottom).
     */
    public record ContentPage(int pageIndex, List<String> questionNumbers, double filledHeight) {
    }

    /**
     * {@code exportedFromInDesign}: false when the file is still exactly as QPaperQC exported it
     * (our own story ids) — never opened in InDesign and exported again, so it carries no real
     * heights and can't have been visually QCed. {@code splitQuestions}: questions whose text and
     * options aren't on one page (a reviewer split them) — a rule that must never be broken.
     */
    public record ParsedPackage(int actualPageCount, List<ParsedQuestion> questions, ProvenanceMeta provenance,
                                List<ContentPage> contentPages, boolean exportedFromInDesign, List<String> splitQuestions) {
        public ParsedPackage(int actualPageCount, List<ParsedQuestion> questions, ProvenanceMeta provenance) {
            this(actualPageCount, questions, provenance, List.of(), true, List.of());
        }
    }

    public ParsedPackage parse(byte[] idmlBytes) throws IOException {
        Map<String, byte[]> files = unzip(idmlBytes);
        if (!files.containsKey("mimetype")) {
            throw new IllegalArgumentException("Not a valid IDML file (missing mimetype entry)");
        }
        if (!files.containsKey("designmap.xml")) {
            throw new IllegalArgumentException("Not a valid IDML file (missing designmap.xml)");
        }

        requireOnePagePerSpread(files);
        int pageCount = parsePageCount(new String(files.get("designmap.xml"), StandardCharsets.UTF_8), files);

        Map<String, Double> frameHeightByParentStory = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Spreads/") && entry.getKey().endsWith(".xml")) {
                collectFrameHeights(new String(entry.getValue(), StandardCharsets.UTF_8), frameHeightByParentStory);
            }
        }

        List<ParsedQuestion> questions = new ArrayList<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Stories/Story_") && entry.getKey().endsWith(".xml")) {
                String xml = new String(entry.getValue(), StandardCharsets.UTF_8);
                if (xml.contains("<Table ")) {
                    questions.addAll(parseTableQuestions(xml));
                } else {
                    parsePlainQuestion(xml, frameHeightByParentStory).ifPresent(questions::add);
                }
            }
        }

        ProvenanceMeta provenance = files.containsKey("XML/BackingStory.xml")
                ? parseProvenance(new String(files.get("XML/BackingStory.xml"), StandardCharsets.UTF_8))
                : null;

        PageLayout layout = readPageLayout(files);
        return new ParsedPackage(pageCount, questions, provenance, layout.pages(), exportedFromInDesign(files),
                layout.splitQuestions());
    }

    /** Our export names its question and rough-work stories {@code qst…}/{@code rws…}; InDesign renames
     * every story when it exports an IDML, so any left means the file never went through InDesign. */
    private static final Pattern OUR_STORY_FILE = Pattern.compile("Stories/Story_(qst|rws)[0-9a-f]{5}\\.xml");

    static boolean exportedFromInDesign(Map<String, byte[]> files) {
        return files.keySet().stream().noneMatch(name -> OUR_STORY_FILE.matcher(name).matches());
    }

    private record PageLayout(List<ContentPage> pages, List<String> splitQuestions) {
    }

    private static final Pattern FRAME_Y = Pattern.compile("ItemTransform=\"1 0 0 1 [\\-0-9.]+ ([\\-0-9.]+)\"");
    private static final Pattern FRAME_X = Pattern.compile("ItemTransform=\"1 0 0 1 ([\\-0-9.]+) [\\-0-9.]+\"");
    private static final Pattern PATH_POINT_ANCHOR_X = Pattern.compile("Anchor=\"([\\d.-]+) ");
    private static final Pattern SPREAD_Y = Pattern.compile("<Spread [^>]*ItemTransform=\"1 0 0 1 [\\-0-9.]+ ([\\-0-9.]+)\"");

    /** {@code right}: in the right-hand column of a two-column page (single-language papers). */
    private record Box(String storyId, double top, double bottom, boolean right) {
    }

    /**
     * Which page each question is on, top to bottom, as the file now stands — the reviewer may have
     * moved questions between pages. Pages are the spreads in their on-canvas order (one page per
     * spread, see {@link #requireOnePagePerSpread}); a question's page is the page its story's
     * frame is on. A story whose frames sit on more than one page — a question (or a table of
     * questions) flowing on to the next page — is reported in {@code splitQuestions}, as is a table
     * that starts with a question's options (its text is on the previous page) or ends with a
     * question's text without its options.
     */
    private PageLayout readPageLayout(Map<String, byte[]> files) {
        List<Map.Entry<String, byte[]>> spreads = new ArrayList<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Spreads/") && entry.getKey().endsWith(".xml")) {
                spreads.add(entry);
            }
        }
        spreads.sort(java.util.Comparator.comparingDouble(e -> spreadY(new String(e.getValue(), StandardCharsets.UTF_8))));

        Map<String, java.util.TreeSet<Integer>> pagesByStory = new HashMap<>();
        List<List<Box>> boxesByPage = new ArrayList<>();
        for (int page = 0; page < spreads.size(); page++) {
            List<Box> boxes = new ArrayList<>();
            Matcher frame = TEXT_FRAME_TAG.matcher(new String(spreads.get(page).getValue(), StandardCharsets.UTF_8));
            while (frame.find()) {
                String storyId = frame.group(1);
                Matcher y = FRAME_Y.matcher(frame.group(0));
                double frameY = y.find() ? Double.parseDouble(y.group(1)) : 0;
                double min = Double.MAX_VALUE;
                double max = -Double.MAX_VALUE;
                Matcher anchor = PATH_POINT_ANCHOR.matcher(frame.group(2));
                while (anchor.find()) {
                    double v = Double.parseDouble(anchor.group(1));
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
                if (min == Double.MAX_VALUE) {
                    min = 0;
                    max = 0;
                }
                Matcher x = FRAME_X.matcher(frame.group(0));
                double frameX = x.find() ? Double.parseDouble(x.group(1)) : 0;
                double minX = Double.MAX_VALUE;
                double maxX = -Double.MAX_VALUE;
                Matcher anchorX = PATH_POINT_ANCHOR_X.matcher(frame.group(2));
                while (anchorX.find()) {
                    double v = Double.parseDouble(anchorX.group(1));
                    minX = Math.min(minX, v);
                    maxX = Math.max(maxX, v);
                }
                boolean right = minX != Double.MAX_VALUE && IdmlTemplateGenerator.inRightColumn(frameX, minX, maxX);
                boxes.add(new Box(storyId, frameY + min, frameY + max, right));
                pagesByStory.computeIfAbsent(storyId, k -> new java.util.TreeSet<>()).add(page);
            }
            // Reading order: down the left column, then down the right (one-column pages: top to bottom).
            boxes.sort(java.util.Comparator.comparing(Box::right).thenComparingDouble(Box::top));
            boxesByPage.add(boxes);
        }

        List<ContentPage> pages = new ArrayList<>();
        java.util.LinkedHashSet<String> split = new java.util.LinkedHashSet<>();
        for (int page = 0; page < boxesByPage.size(); page++) {
            List<String> questionNumbers = new ArrayList<>();
            double[] tableHeight = {0, 0}; // per column: left, right (two one-column tables side by side)
            double[] boxesTop = {Double.MAX_VALUE, Double.MAX_VALUE}; // per column: left, right
            double[] boxesBottom = {-Double.MAX_VALUE, -Double.MAX_VALUE};
            for (Box box : boxesByPage.get(page)) {
                byte[] storyBytes = files.get("Stories/Story_" + box.storyId() + ".xml");
                if (storyBytes == null) {
                    continue;
                }
                String storyXml = new String(storyBytes, StandardCharsets.UTF_8);
                boolean onSeveralPages = pagesByStory.get(box.storyId()).size() > 1;
                if (storyXml.contains("<Table ")) {
                    TableLayout table = tableLayout(storyXml);
                    if (table.startsWithOptions() && !pages.isEmpty()) {
                        List<String> previous = pages.get(pages.size() - 1).questionNumbers();
                        split.add(previous.get(previous.size() - 1));
                    }
                    if (table.questionNumbers().isEmpty()) {
                        continue;
                    }
                    if (onSeveralPages) {
                        split.addAll(table.questionNumbers());
                    }
                    split.addAll(table.splitQuestions());
                    if (pagesByStory.get(box.storyId()).first() == page) { // a table flowing on is counted once
                        questionNumbers.addAll(table.questionNumbers());
                        tableHeight[box.right() ? 1 : 0] += table.height();
                    }
                } else {
                    String qnum = questionNumberFrom(IdmlTemplateGenerator.withoutGroupHeadings(storyXml));
                    if (qnum == null) {
                        continue; // rough work, a cover, a page number…
                    }
                    if (onSeveralPages) {
                        split.add(qnum);
                    }
                    if (pagesByStory.get(box.storyId()).first() == page) {
                        questionNumbers.add(qnum);
                        int column = box.right() ? 1 : 0;
                        boxesTop[column] = Math.min(boxesTop[column], box.top());
                        boxesBottom[column] = Math.max(boxesBottom[column], box.bottom());
                    }
                }
            }
            if (!questionNumbers.isEmpty()) {
                // Two columns: the page is as full as its fuller column.
                double boxesHeight = Math.max(boxesBottom[0] > boxesTop[0] ? boxesBottom[0] - boxesTop[0] : 0,
                        boxesBottom[1] > boxesTop[1] ? boxesBottom[1] - boxesTop[1] : 0);
                double filled = Math.max(tableHeight[0], tableHeight[1]) + boxesHeight;
                pages.add(new ContentPage(page, questionNumbers, filled));
            }
        }
        return new PageLayout(pages, new ArrayList<>(split));
    }

    private static double spreadY(String spreadXml) {
        Matcher m = SPREAD_Y.matcher(spreadXml);
        return m.find() ? Double.parseDouble(m.group(1)) : 0;
    }

    private record TableLayout(List<String> questionNumbers, double height, List<String> splitQuestions,
                               boolean startsWithOptions) {
    }

    /** A page table's questions in row order, its rows' total height, and any question it splits:
     * options before the first question text (their text is elsewhere), or a last question whose
     * options aren't in the table. */
    private TableLayout tableLayout(String storyXml) {
        Map<Integer, Double> heights = new TreeMap<>();
        Matcher rowMatcher = ROW_TAG.matcher(storyXml);
        while (rowMatcher.find()) {
            String name = attr(rowMatcher.group(0), "Name");
            if (name == null) {
                continue;
            }
            String single = attr(rowMatcher.group(0), "SingleRowHeight");
            String minimum = attr(rowMatcher.group(0), "MinimumHeight");
            heights.put(Integer.parseInt(name), single != null ? Double.parseDouble(single)
                    : minimum != null ? Double.parseDouble(minimum) : 0);
        }
        Map<Integer, String> col0 = new TreeMap<>();
        Matcher cell = CELL_TAG.matcher(storyXml);
        while (cell.find()) {
            String[] parts = cell.group(1).split(":");
            if (parts.length == 2 && "0".equals(parts[0])) {
                col0.put(Integer.parseInt(parts[1]), cell.group(2));
            }
        }
        List<String> numbers = new ArrayList<>();
        List<String> split = new ArrayList<>();
        String current = null;
        boolean currentHasOptions = false;
        boolean startsWithOptions = false;
        for (Map.Entry<Integer, String> row : col0.entrySet()) {
            RowType type = classifyRow(row.getValue());
            boolean hasOptions = row.getValue().contains("ParagraphStyle/English\"")
                    || row.getValue().contains("ParagraphStyle/Option Hindi Style\"");
            if (type == RowType.STEM) {
                if (current != null && !currentHasOptions) {
                    split.add(current);
                }
                current = questionNumberFrom(row.getValue());
                numbers.add(current);
                currentHasOptions = hasOptions; // one-row layout: text and options share the row
            } else if (type == RowType.OPTIONS || type == RowType.IMAGE) {
                if (current == null && type == RowType.OPTIONS) {
                    startsWithOptions = true; // their question's text is on an earlier page
                }
                currentHasOptions |= hasOptions;
            }
        }
        if (current != null && !currentHasOptions) {
            split.add(current);
        }
        double height = heights.values().stream().mapToDouble(Double::doubleValue).sum();
        return new TableLayout(numbers, height, split, startsWithOptions);
    }

    private ProvenanceMeta parseProvenance(String backingStoryXml) {
        Matcher metaMatcher = QPAPERQC_META_TAG.matcher(backingStoryXml);
        if (!metaMatcher.find()) {
            return null;
        }
        String body = metaMatcher.group(1);
        Map<String, String> attributes = new HashMap<>();
        Matcher attrMatcher = XML_ATTRIBUTE_TAG.matcher(body);
        while (attrMatcher.find()) {
            attributes.put(attrMatcher.group(1), unescape(attrMatcher.group(2)));
        }
        return new ProvenanceMeta(
                attributes.get("manuscriptId"), attributes.get("manuscriptName"),
                attributes.get("generatedAt"), attributes.get("signature"));
    }

    private static String unescape(String text) {
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    static final String FACING_PAGES_MESSAGE = "This IDML has Facing Pages turned on — pages are paired into two-page "
            + "spreads, so questions cannot be jumbled page by page. In InDesign, open File → Document Setup, untick "
            + "Facing Pages, save, then export the IDML again and import that file.";

    /**
     * Jumbling moves pages by moving spreads, so every spread must hold one page — the way the
     * export writes it. A typesetter who turns on Facing Pages pairs them up; such a file is refused
     * with what to change in InDesign.
     */
    static void requireOnePagePerSpread(Map<String, byte[]> files) {
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Spreads/") && entry.getKey().endsWith(".xml")) {
                Matcher page = PAGE_ELEMENT.matcher(new String(entry.getValue(), StandardCharsets.UTF_8));
                int pages = 0;
                while (page.find()) {
                    pages++;
                }
                if (pages > 1) {
                    throw new IllegalArgumentException(FACING_PAGES_MESSAGE);
                }
            }
        }
    }

    /** The document's pages: the sections' lengths added up (each section covers a run of pages),
     * or — when the file has no usable section — the pages counted on its spreads. */
    private int parsePageCount(String designmap, Map<String, byte[]> files) {
        int total = 0;
        boolean found = false;
        Matcher matcher = SECTION_TAG.matcher(designmap);
        while (matcher.find()) {
            String length = attr(matcher.group(0), "Length");
            if (length != null && length.matches("\\d+")) {
                total += Integer.parseInt(length);
                found = true;
            }
        }
        if (found && total > 0) {
            return total;
        }
        int pages = 0;
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Spreads/") && entry.getKey().endsWith(".xml")) {
                Matcher page = PAGE_ELEMENT.matcher(new String(entry.getValue(), StandardCharsets.UTF_8));
                while (page.find()) {
                    pages++;
                }
            }
        }
        if (pages == 0) {
            throw new IllegalArgumentException("Could not find the page count — the file has no sections or pages");
        }
        return pages;
    }

    /** Single-language (independent-frame) mode: the real height lives on the TextFrame in the
     * Spread, not in the Story — its box's local height is the max Y among its PathGeometry anchors. */
    private void collectFrameHeights(String spreadXml, Map<String, Double> out) {
        Matcher matcher = TEXT_FRAME_TAG.matcher(spreadXml);
        while (matcher.find()) {
            String parentStory = matcher.group(1);
            String body = matcher.group(2);
            double maxY = 0;
            Matcher anchorMatcher = PATH_POINT_ANCHOR.matcher(body);
            while (anchorMatcher.find()) {
                maxY = Math.max(maxY, Double.parseDouble(anchorMatcher.group(1)));
            }
            out.merge(parentStory, maxY, Math::max);
        }
    }

    private enum RowType { HEADING, STEM, IMAGE, OPTIONS, UNKNOWN }

    private List<ParsedQuestion> parseTableQuestions(String storyXml) {
        Map<Integer, Double> rowHeightByIndex = new TreeMap<>();
        Matcher rowMatcher = ROW_TAG.matcher(storyXml);
        while (rowMatcher.find()) {
            String tag = rowMatcher.group(0);
            String name = attr(tag, "Name");
            if (name == null) {
                continue;
            }
            String singleRowHeight = attr(tag, "SingleRowHeight");
            String minimumHeight = attr(tag, "MinimumHeight");
            double height = singleRowHeight != null ? Double.parseDouble(singleRowHeight)
                    : minimumHeight != null ? Double.parseDouble(minimumHeight) : 0;
            rowHeightByIndex.put(Integer.parseInt(name), height);
        }

        // Column 0's cell classifies the row and (for stem rows) gives the question number — both
        // columns share the row type by construction. Images are looked for in every column: a
        // reviewer may place a figure in either language's cell.
        Map<Integer, String> col0BodyByRow = new TreeMap<>();
        Map<Integer, StringBuilder> allBodiesByRow = new TreeMap<>();
        Matcher cellMatcher = CELL_TAG.matcher(storyXml);
        while (cellMatcher.find()) {
            String name = cellMatcher.group(1); // "col:row"
            String[] parts = name.split(":");
            if (parts.length != 2) {
                continue;
            }
            int row = Integer.parseInt(parts[1]);
            allBodiesByRow.computeIfAbsent(row, k -> new StringBuilder()).append(cellMatcher.group(2));
            if ("0".equals(parts[0])) {
                col0BodyByRow.put(row, cellMatcher.group(2));
            }
        }

        List<ParsedQuestion> result = new ArrayList<>();
        String currentQuestionNumber = null;
        double currentHeight = 0;
        boolean currentHasImage = false;
        byte[] currentImageBytes = null;
        String currentImageExtension = null;
        boolean currentImageNotEmbedded = false;
        String currentImageLinkedFilename = null;
        double pendingHeadingHeight = 0; // heading rows belong to the question below them
        ImageExtraction pendingHeadingImage = ImageExtraction.NONE; // e.g. a shared figure placed in one

        for (Map.Entry<Integer, Double> rowEntry : rowHeightByIndex.entrySet()) {
            String body = col0BodyByRow.get(rowEntry.getKey());
            if (body == null) {
                continue;
            }
            RowType type = classifyRow(body);
            if (type == RowType.HEADING) {
                pendingHeadingHeight += rowEntry.getValue();
                StringBuilder headingBodies = allBodiesByRow.get(rowEntry.getKey());
                if (!pendingHeadingImage.present() && headingBodies != null) {
                    pendingHeadingImage = extractImage(headingBodies.toString());
                }
                continue;
            }
            if (type == RowType.STEM) {
                if (currentQuestionNumber != null) {
                    result.add(new ParsedQuestion(currentQuestionNumber, currentHeight, currentHasImage,
                            currentImageBytes, currentImageExtension, currentImageNotEmbedded, currentImageLinkedFilename));
                }
                currentQuestionNumber = questionNumberFrom(body);
                currentHeight = rowEntry.getValue() + pendingHeadingHeight;
                pendingHeadingHeight = 0;
                currentHasImage = pendingHeadingImage.present();
                currentImageBytes = pendingHeadingImage.bytes();
                currentImageExtension = pendingHeadingImage.extension();
                currentImageNotEmbedded = pendingHeadingImage.placedButNotEmbedded();
                currentImageLinkedFilename = pendingHeadingImage.linkedFilename();
                pendingHeadingImage = ImageExtraction.NONE;
            }
            if (currentQuestionNumber != null) {
                if (type != RowType.STEM) {
                    currentHeight += rowEntry.getValue();
                }
                // The generator's own image row, or a figure the reviewer placed anywhere in the
                // question's cells (in the question text, or among the options).
                StringBuilder rowBodies = allBodiesByRow.get(rowEntry.getKey());
                ImageExtraction extraction = currentHasImage || rowBodies == null
                        ? ImageExtraction.NONE : extractImage(rowBodies.toString());
                if (extraction.present()) {
                    currentHasImage = extraction.present();
                    currentImageBytes = extraction.bytes();
                    currentImageExtension = extraction.extension();
                    currentImageNotEmbedded = extraction.placedButNotEmbedded();
                    currentImageLinkedFilename = extraction.linkedFilename();
                }
            }
        }
        if (currentQuestionNumber != null) {
            result.add(new ParsedQuestion(currentQuestionNumber, currentHeight, currentHasImage,
                    currentImageBytes, currentImageExtension, currentImageNotEmbedded, currentImageLinkedFilename));
        }
        return result;
    }

    private java.util.Optional<ParsedQuestion> parsePlainQuestion(String storyXml, Map<String, Double> frameHeightByParentStory) {
        Matcher selfMatcher = STORY_SELF.matcher(storyXml);
        if (!selfMatcher.find()) {
            return java.util.Optional.empty();
        }
        String storyId = selfMatcher.group(1);
        String qnum = questionNumberFrom(IdmlTemplateGenerator.withoutGroupHeadings(storyXml));
        if (qnum == null) {
            return java.util.Optional.empty(); // not a question story (rough-work / header / footer / a cover page)
        }
        double height = frameHeightByParentStory.getOrDefault(storyId, 0.0);
        ImageExtraction extraction = extractImage(storyXml);
        return java.util.Optional.of(new ParsedQuestion(qnum, height, extraction.present(),
                extraction.bytes(), extraction.extension(), extraction.placedButNotEmbedded(), extraction.linkedFilename()));
    }

    private RowType classifyRow(String cellBody) {
        if (IdmlTemplateGenerator.hasGroupHeading(cellBody)) {
            return RowType.HEADING;
        }
        if (cellBody.contains("ParagraphStyle/number") || cellBody.contains("ParagraphStyle/Number Hindi")) {
            return RowType.STEM;
        }
        if (cellBody.contains("ParagraphStyle/English") || cellBody.contains("ParagraphStyle/Option Hindi Style")) {
            return RowType.OPTIONS;
        }
        if (cellBody.contains("<Rectangle ") && cellBody.contains("ContentType=\"GraphicType\"")) {
            return RowType.IMAGE;
        }
        return RowType.UNKNOWN;
    }

    /** Inverse of how the generator writes stem Content: "{qnum}.\t{text}" — split on the first
     * literal tab, strip a trailing ".", format-agnostic (question numbers aren't assumed numeric). */
    private String questionNumberFrom(String xmlFragment) {
        return IdmlStemNumber.find(xmlFragment);
    }

    private record ImageExtraction(boolean present, byte[] bytes, String extension, boolean placedButNotEmbedded,
                                    String linkedFilename) {
        static final ImageExtraction NONE = new ImageExtraction(false, null, null, false, null);
    }

    private ImageExtraction extractImage(String xmlFragment) {
        Matcher imageMatcher = IMAGE_TAG.matcher(xmlFragment);
        if (!imageMatcher.find()) {
            return ImageExtraction.NONE; // still the empty placeholder — no Image element at all
        }
        String imageBlock = imageMatcher.group(0);

        String linkFilename = null;
        Matcher linkMatcher = LINK_TAG.matcher(imageBlock);
        if (linkMatcher.find()) {
            String uri = attr(linkMatcher.group(0), "LinkResourceURI");
            if (uri != null) {
                int slash = Math.max(uri.lastIndexOf('/'), uri.lastIndexOf('\\'));
                linkFilename = slash >= 0 ? uri.substring(slash + 1) : uri;
            }
        }

        // Embedded only when InDesign says so: a linked image's block still carries a <Contents>
        // CDATA — its XMP metadata, not the picture — which must never be mistaken for the image.
        String withoutMetadata = imageBlock.replaceAll("(?s)<MetadataPacketPreference>.*?</MetadataPacketPreference>", "");
        boolean embedded = linkMatcher.find(0) && "Embedded".equals(attr(linkMatcher.group(0), "StoredState"));
        Matcher cdataMatcher = CONTENTS_CDATA.matcher(withoutMetadata);
        if (!embedded || !cdataMatcher.find()) {
            // Placed but not embedded — bytes live on the human's own machine, unavailable here.
            // linkFilename is what a separately-uploaded "linked images" file must be named to match.
            return new ImageExtraction(true, null, null, true, linkFilename);
        }
        byte[] bytes = Base64.getMimeDecoder().decode(cdataMatcher.group(1).trim());

        String extension = ".bin";
        if (linkFilename != null) {
            int dot = linkFilename.lastIndexOf('.');
            if (dot >= 0) {
                extension = linkFilename.substring(dot);
            }
        }
        return new ImageExtraction(true, bytes, extension, false, linkFilename);
    }

    private static String attr(String tag, String name) {
        Matcher matcher = Pattern.compile(Pattern.quote(name) + "=\"([^\"]*)\"").matcher(tag);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        return files;
    }
}
