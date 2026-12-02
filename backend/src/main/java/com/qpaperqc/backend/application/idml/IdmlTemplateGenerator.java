package com.qpaperqc.backend.application.idml;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Literal Java port of {@code docs/idml-generator-reference/generate_template_v2_tworow.py} (and
 * its one-row sibling) — every constant and structural fix here was earned through a real
 * InDesign round-trip failure during that script's development, not a stylistic choice. Nothing
 * in this class should be "improved" relative to that reference without re-validating via a real
 * round-trip, the same way every fix in the Python source was validated.
 *
 * Donor assets (Resources/MasterSpreads/META-INF/mimetype/Tags/BackingStory/designmap skeleton)
 * are the same real, InDesign-authored files the Python script cloned from {@code Sociology.idml}
 * — packaged under {@code classpath:idml/donor-base/}.
 */
@Component
public class IdmlTemplateGenerator {

    // Real, proven values read directly from Sociology.idml — not guessed. Package-visible (not
    // private) because JumblingIdmlAssemblyService needs the exact same geometry to renumber real
    // spreads after physically reordering pages — duplicating these would risk the two drifting apart.
    static final double PAGE_WIDTH = 576;
    static final double PAGE_HEIGHT = 720;
    static final double MARGIN = 36;
    private static final double FRAME_WIDTH = PAGE_WIDTH - 2 * MARGIN;
    static final double PAGE_TX = -PAGE_WIDTH / 2;
    static final double PAGE_TY = -PAGE_HEIGHT / 2;
    private static final String LAYER = "uba";
    private static final String MASTER = "ubb";
    static final double SPREAD_Y_GAP = 180;
    private static final double COLUMN_GUTTER = 18;
    private static final int FONT_SIZE = 12;
    /** English text is set in Minion Pro — it has the superscript/subscript digits, Greek letters and
     * accent marks question papers use, which the template's Adobe Devanagari lacks. Hindi/Marathi
     * text stays in Adobe Devanagari (Minion Pro has no Devanagari). */
    static final String ENGLISH_FONT = "Minion Pro";
    private static final String[] ENGLISH_STYLES = {"number", "English"};

    /** Space between two single-language question boxes on a page. */
    static final double SINGLE_BOX_GAP = 10;
    private static final int IMAGE_BOX_HEIGHT = 40;
    private static final int STEM_ROW_HEIGHT = 12;
    private static final int IMAGE_ROW_HEIGHT = IMAGE_BOX_HEIGHT;
    private static final int OPTIONS_ROW_HEIGHT = 20;
    /** Heading rows: the smallest height InDesign keeps — empty ones collapse to this, filled ones
     * grow to fit their text. */
    private static final String HEADING_ROW_MIN_HEIGHT = "0.5";
    private static final String EMPTY_HEADING_POINT_SIZE = "0.1";

    private static final String DONOR_BASE = "idml/donor-base/";
    private static final String[] DONOR_FILES = {
            "mimetype",
            "META-INF/container.xml",
            "META-INF/metadata.xml",
            "MasterSpreads/MasterSpread_ubb.xml",
            "Resources/Fonts.xml",
            "Resources/Graphic.xml",
            "Resources/Preferences.xml",
            "Resources/Styles.xml",
            "Stories/Story_uf9.xml",
            "Stories/Story_u10f.xml",
            "XML/Tags.xml",
            "XML/BackingStory.xml",
            "designmap.xml",
    };

    public enum Language { SINGLE, BILINGUAL }

    public enum RowFormat { ONE_ROW, TWO_ROW }

    /** Single-language papers: questions in one column across the page, or in two columns — down
     * the left column, then down the right. (Bilingual papers always have a column per language.) */
    public enum Columns { ONE_COLUMN, TWO_COLUMN }

    /** Width of each question column in the two-column layout — the same as a bilingual language column. */
    static final double TWO_COLUMN_WIDTH = (PAGE_WIDTH - 2 * MARGIN - 18) / 2;
    /** Left edge of the right-hand column. */
    static final double RIGHT_COLUMN_X = PAGE_TX + MARGIN + TWO_COLUMN_WIDTH + 18;
    /** Bottom of a content page's usable area. */
    static final double CONTENT_BOTTOM = PAGE_TY + PAGE_HEIGHT - MARGIN;

    /** Whether a question box sits in the right-hand column of a two-column page: it is a column-wide
     * box (clearly narrower than the full text width — a full-width one-column box nudged sideways in
     * InDesign is not a column) whose middle is right of the page's centre line (x = 0; the page runs
     * from PAGE_TX to -PAGE_TX). */
    static boolean inRightColumn(double frameX, double minAnchorX, double maxAnchorX) {
        boolean columnWide = maxAnchorX - minAnchorX < (FRAME_WIDTH + TWO_COLUMN_WIDTH) / 2;
        return columnWide && frameX + (minAnchorX + maxAnchorX) / 2 > 0;
    }

    /** One logical question. {@code stemHi}/{@code optionsHi} are unused (may be null/empty) for SINGLE. */
    public record Question(
            String questionNumber,
            String stemEn,
            List<String> optionsEn,
            String stemHi,
            List<String> optionsHi,
            boolean hasImage
    ) {
    }

    /**
     * The heading printed above a question — a section's label and instruction, or a passage — in
     * each language column ({@code other} is unused for SINGLE). Used only by the heading-row
     * layout; see {@link #generate(List, Language, RowFormat, int, int, String, String, List)}.
     */
    public record GroupHeading(String english, String other) {
    }

    /** Paragraph style of heading rows — how InDesign styles them, and how an import recognises them. */
    static final String GROUP_HEADING_STYLE = "Group Heading";

    /** One heading paragraph as InDesign writes it (paragraph ranges never nest). */
    static final java.util.regex.Pattern GROUP_HEADING_PARAGRAPH = java.util.regex.Pattern.compile(
            "[\\t ]*<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/" + GROUP_HEADING_STYLE
                    + "\"[^>]*>.*?</ParagraphStyleRange>\\n?", java.util.regex.Pattern.DOTALL);

    /** True if this cell / story fragment holds a heading paragraph. */
    static boolean hasGroupHeading(String xml) {
        return xml.contains("ParagraphStyle/" + GROUP_HEADING_STYLE + "\"");
    }

    /** The fragment without its heading paragraphs — so heading text is never read as a question. */
    static String withoutGroupHeadings(String xml) {
        return hasGroupHeading(xml) ? GROUP_HEADING_PARAGRAPH.matcher(xml).replaceAll("") : xml;
    }

    /** Fresh per generate() call — mirrors the Python script's module-level mutable counter,
     * scoped per-request instead of shared, since this service is a singleton bean. */
    private static final class Ctx {
        int counter = 0;
        double fontSize = FONT_SIZE;
        /** Question number -> its passage/figure group, for the group labels (empty: no groups). */
        Map<String, Integer> groupByQuestion = Map.of();

        /** Question text's size — and, when not the template's 12 pt, its line spacing scaled to match
         * (the template's styles fix it at 16 pt, so a smaller size alone would save no height). */
        /** Font size and spacing — the paper's, and any question's own (Export to IDML screen). */
        IdmlFormat format = IdmlFormat.standard(FONT_SIZE);
        /** The question being written (its own settings apply); null outside a question. */
        String current;

        /** A bilingual paper (its Hindi column may have its own size). */
        boolean bilingual;

        double size(boolean otherColumn) {
            if (current == null) {
                return fontSize;
            }
            return otherColumn && bilingual ? format.otherFontSize(current) : format.fontSize(current);
        }

        String textAttributes(boolean otherColumn) {
            return " PointSize=\"" + formatPoints(size(otherColumn)) + "\"";
        }

        String textProperties(boolean otherColumn) {
            double size = size(otherColumn);
            return size == FONT_SIZE ? "" : "<Leading type=\"unit\">" + formatPoints(16 * size / FONT_SIZE) + "</Leading>";
        }

        Double ownAfterQuestion() {
            return current == null ? null : format.spaceAfterQuestion(current);
        }

        /** Space after the question text when it shares its cell or box with the options (standard 1 pt). */
        double afterQuestion() {
            Double own = ownAfterQuestion();
            return own != null ? own : 1;
        }

        /** Bottom padding of the cell holding the options (standard 6 pt) — the space after the options. */
        double afterOptionsInset() {
            Double own = current == null ? null : format.spaceAfterOptions(current);
            return own != null ? own : 6;
        }

        String nextId(String prefix) {
            counter++;
            return String.format(Locale.ROOT, "%s%05x", prefix, counter);
        }
    }

    private final IdmlSignatureService signatureService;

    public IdmlTemplateGenerator(IdmlSignatureService signatureService) {
        this.signatureService = signatureService;
    }

    public byte[] generate(List<Question> questions, Language language, RowFormat rowFormat,
                            int questionsPerPage, int roughWorkPages,
                            String manuscriptId, String manuscriptName) throws IOException {
        return generate(questions, language, rowFormat, questionsPerPage, roughWorkPages, manuscriptId, manuscriptName, null);
    }

    /**
     * The heading-row layout, for papers with sections or groups, when {@code headings} is given
     * (one entry per question, null where it has no heading): every question gets a heading row on
     * top (bilingual table), or a heading paragraph when it has one (single language). An empty
     * heading row collapses to a hairline; a filled one grows to fit its text. With
     * {@code headings == null} the output is exactly the standard layout.
     */
    public byte[] generate(List<Question> questions, Language language, RowFormat rowFormat,
                            int questionsPerPage, int roughWorkPages,
                            String manuscriptId, String manuscriptName, List<GroupHeading> headings) throws IOException {
        return generate(questions, language, rowFormat, IdmlPagePlanner.fixed(questions.size(), questionsPerPage),
                roughWorkPages, manuscriptId, manuscriptName, headings, FONT_SIZE, null);
    }

    /**
     * The general form: {@code pageSizes} is the number of questions on each content page (see
     * {@link IdmlPagePlanner}); {@code fontSize} the question text's size (12 = the template's
     * layout, unchanged). For single-language papers, {@code estimatedHeights} (one per question)
     * stacks each page's question boxes one below the other at their estimated heights; without it
     * the page is cut into equal slots, as before.
     */
    public byte[] generate(List<Question> questions, Language language, RowFormat rowFormat,
                            List<Integer> pageSizes, int roughWorkPages,
                            String manuscriptId, String manuscriptName, List<GroupHeading> headings,
                            double fontSize, List<Double> estimatedHeights) throws IOException {
        return generate(questions, language, rowFormat, Columns.ONE_COLUMN, pageSizes, roughWorkPages, manuscriptId,
                manuscriptName, headings, fontSize, estimatedHeights);
    }

    /** As above; {@code columns} lays a single-language paper's questions in one or two columns
     * (two needs {@code estimatedHeights}, to know where the left column ends). */
    public byte[] generate(List<Question> questions, Language language, RowFormat rowFormat, Columns columns,
                            List<Integer> pageSizes, int roughWorkPages,
                            String manuscriptId, String manuscriptName, List<GroupHeading> headings,
                            double fontSize, List<Double> estimatedHeights) throws IOException {
        return generate(questions, language, rowFormat, columns, pageSizes, roughWorkPages, manuscriptId, manuscriptName,
                headings, fontSize, estimatedHeights, null);
    }

    /** As above; {@code groupKeys} (aligned with {@code questions}, null entries for questions in no group)
     * labels every question of a passage/figure group with its group in the file — invisible, kept by
     * InDesign — so the "Pull questions forward" InDesign script can keep a group together. */
    public byte[] generate(List<Question> questions, Language language, RowFormat rowFormat, Columns columns,
                            List<Integer> pageSizes, int roughWorkPages,
                            String manuscriptId, String manuscriptName, List<GroupHeading> headings,
                            double fontSize, List<Double> estimatedHeights, List<Integer> groupKeys) throws IOException {
        return generate(questions, language, rowFormat, columns, pageSizes, roughWorkPages, manuscriptId, manuscriptName,
                headings, IdmlFormat.standard(fontSize), estimatedHeights, groupKeys);
    }

    /** As above, with the paper's and each question's font size and spacing ({@link IdmlFormat}). */
    public byte[] generate(List<Question> questions, Language language, RowFormat rowFormat, Columns columns,
                            List<Integer> pageSizes, int roughWorkPages,
                            String manuscriptId, String manuscriptName, List<GroupHeading> headings,
                            IdmlFormat format, List<Double> estimatedHeights, List<Integer> groupKeys) throws IOException {
        double fontSize = format.fontSize();
        boolean twoColumns = language == Language.SINGLE && columns == Columns.TWO_COLUMN;
        if (twoColumns && estimatedHeights == null) {
            throw new IllegalArgumentException("The two-column layout needs each question's estimated height");
        }
        if (pageSizes.stream().mapToInt(Integer::intValue).sum() != questions.size()) {
            throw new IllegalArgumentException("Page plan covers " + pageSizes.stream().mapToInt(Integer::intValue).sum()
                    + " questions but the paper has " + questions.size());
        }
        Ctx ctx = new Ctx();
        ctx.fontSize = fontSize;
        ctx.format = format;
        ctx.bilingual = language == Language.BILINGUAL;
        if (groupKeys != null) {
            Map<String, Integer> groups = new java.util.HashMap<>();
            for (int i = 0; i < questions.size() && i < groupKeys.size(); i++) {
                if (groupKeys.get(i) != null) {
                    groups.put(questions.get(i).questionNumber(), groupKeys.get(i));
                }
            }
            ctx.groupByQuestion = groups;
        }
        TreeMap<String, byte[]> files = new TreeMap<>(); // relative path -> bytes, mimetype handled separately

        for (String donorFile : DONOR_FILES) {
            files.put(donorFile, readClasspathBytes(DONOR_BASE + donorFile));
        }

        // QPaperQCMeta provenance block — proves this file genuinely came from this system and
        // which manuscript it belongs to. Real, InDesign-round-tripped XML shape (unplaced
        // XMLElement in BackingStory.xml, never referenced by any Story/Frame so it can't affect
        // rendering), confirmed against a reference file, not a new guess.
        String generatedAt = OffsetDateTime.now().format(DateTimeFormatter.ISO_INSTANT);
        String signature = signatureService.sign(manuscriptId, manuscriptName, generatedAt);
        String backingStoryXml = new String(files.get("XML/BackingStory.xml"), StandardCharsets.UTF_8)
                .replace("__MANUSCRIPT_ID__", escape(manuscriptId))
                .replace("__MANUSCRIPT_NAME__", escape(manuscriptName))
                .replace("__GENERATED_AT__", escape(generatedAt))
                .replace("__SIGNATURE__", escape(signature));
        files.put("XML/BackingStory.xml", backingStoryXml.getBytes(StandardCharsets.UTF_8));

        // World-Ready Paragraph Composer on the Hindi text only. The real donor's paragraph
        // styles default to plain "HL Composer" (standard Adobe Paragraph Composer, apparently
        // the internal name in this InDesign build) — the actual IDML value for World-Ready is
        // "HL Composer Optyca" (confirmed via Adobe community references, not guessed).
        String stylesXml = new String(files.get("Resources/Styles.xml"), StandardCharsets.UTF_8);
        for (String hindiStyle : new String[]{"Number Hindi", "Option Hindi Style"}) {
            Pattern pattern = Pattern.compile(
                    "(<ParagraphStyle Self=\"ParagraphStyle/" + Pattern.quote(hindiStyle) + "\"[^>]*Composer=\")HL Composer(\")");
            Matcher matcher = pattern.matcher(stylesXml);
            StringBuilder replaced = new StringBuilder();
            int count = 0;
            while (matcher.find()) {
                matcher.appendReplacement(replaced, Matcher.quoteReplacement(matcher.group(1) + "HL Composer Optyca" + matcher.group(2)));
                count++;
            }
            matcher.appendTail(replaced);
            if (count != 1) {
                throw new IllegalStateException("expected exactly one Composer attribute on '" + hindiStyle + "', found " + count);
            }
            stylesXml = replaced.toString();
        }
        for (String englishStyle : ENGLISH_STYLES) {
            stylesXml = withStyleFont(stylesXml, englishStyle, ENGLISH_FONT);
        }
        if (headings != null) {
            stylesXml = withGroupHeadingStyle(stylesXml, fontSize);
        }
        files.put("Resources/Styles.xml", stylesXml.getBytes(StandardCharsets.UTF_8));

        List<String> allStoryIds = new ArrayList<>();
        List<String> allSpreadIds = new ArrayList<>();
        List<String> framesByPage = new ArrayList<>(); // one concatenated frames-xml blob per page

        if (language == Language.BILINGUAL) {
            double colWidth = (FRAME_WIDTH - COLUMN_GUTTER) / 2;
            int pageStart = 0;
            for (int pageSize : pageSizes) {
                int pageEnd = pageStart + pageSize;
                List<Question> pageQuestions = questions.subList(pageStart, pageEnd);
                String storyId = ctx.nextId("qst");
                String tableId = ctx.nextId("tbl");
                List<GroupHeading> pageHeadings = headings == null ? null : headings.subList(pageStart, pageEnd);
                pageStart = pageEnd;
                String storyXml = bilingualTableStoryXml(ctx, storyId, tableId, colWidth, pageQuestions, rowFormat, pageHeadings);
                files.put("Stories/Story_" + storyId + ".xml", storyXml.getBytes(StandardCharsets.UTF_8));
                allStoryIds.add(storyId);

                String frameId = ctx.nextId("qfr");
                double x = PAGE_TX + MARGIN;
                double y = PAGE_TY + MARGIN;
                String frame = textFrameXml(frameId, storyId, x, y, FRAME_WIDTH, PAGE_HEIGHT - 2 * MARGIN);
                framesByPage.add(frame);
            }
        } else if (twoColumns) {
            // Two columns of a single-language paper: a one-column table down each side, one question
            // per row. A row that comes out taller than estimated pushes the rows below it down — the
            // questions can't run into each other the way separate boxes could.
            int qi = 0;
            for (int pageSize : pageSizes) {
                List<Question> pageQuestions = questions.subList(qi, qi + pageSize);
                List<GroupHeading> pageHeadings = headings == null ? null : headings.subList(qi, qi + pageSize);
                int leftCount = leftColumnCount(estimatedHeights.subList(qi, qi + pageSize));
                StringBuilder pageFrames = new StringBuilder();
                for (int side = 0; side < 2; side++) {
                    int from = side == 0 ? 0 : leftCount;
                    int to = side == 0 ? leftCount : pageSize;
                    // Both tables are always written — an empty column gets one blank row — so every page
                    // has its two columns, and jumbling can fill either.
                    String storyId = ctx.nextId("qst");
                    String tableId = ctx.nextId("tbl");
                    String storyXml = singleColumnTableStoryXml(ctx, storyId, tableId, TWO_COLUMN_WIDTH,
                            pageQuestions.subList(from, to), pageHeadings == null ? null : pageHeadings.subList(from, to));
                    files.put("Stories/Story_" + storyId + ".xml", storyXml.getBytes(StandardCharsets.UTF_8));
                    allStoryIds.add(storyId);
                    pageFrames.append(textFrameXml(ctx.nextId("qfr"), storyId, side == 0 ? PAGE_TX + MARGIN : RIGHT_COLUMN_X,
                            PAGE_TY + MARGIN, TWO_COLUMN_WIDTH, PAGE_HEIGHT - 2 * MARGIN));
                }
                framesByPage.add(pageFrames.toString());
                qi += pageSize;
            }
        } else {
            // Each question is its own box. With estimated heights the boxes are stacked one below
            // the other (SINGLE_BOX_GAP apart), so a long question pushes the next one down instead
            // of growing into it; without, the page is cut into equal slots (the original layout).
            int qi = 0;
            for (int pageSize : pageSizes) {
                StringBuilder pageFrames = new StringBuilder();
                double slotHeight = (PAGE_HEIGHT - 2 * MARGIN) / Math.max(1, pageSize);
                double y = PAGE_TY + MARGIN;
                boolean rightColumn = false;
                for (int slot = 0; slot < pageSize; slot++, qi++) {
                    Question q = questions.get(qi);
                    GroupHeading heading = headings == null ? null : headings.get(qi);
                    String storyId = ctx.nextId("qst");
                    ctx.current = q.questionNumber();
                    // A single-language paper may be in Hindi/Marathi (or hold both languages as separate
                    // entries): Devanagari text gets the Hindi styles — Adobe Devanagari with the world-ready
                    // composer — and English text the English ones (Minion Pro).
                    boolean devanagari = hasDevanagari(q.stemEn(), q.optionsEn());
                    String storyXml = stemOptionsStoryXml(ctx, storyId, q.questionNumber(),
                            devanagari ? "Number Hindi" : "number", devanagari ? "Option Hindi Style" : "English",
                            q.stemEn(), q.optionsEn(), q.hasImage(), heading == null ? null : heading.english());
                    files.put("Stories/Story_" + storyId + ".xml", storyXml.getBytes(StandardCharsets.UTF_8));
                    allStoryIds.add(storyId);

                    double boxHeight = estimatedHeights == null ? slotHeight - SINGLE_BOX_GAP : estimatedHeights.get(qi);
                    if (twoColumns && !rightColumn && slot > 0 && y + boxHeight > CONTENT_BOTTOM - IdmlPagePlanner.SAFETY_MARGIN) {
                        // The left column is full: the rest of the page's questions go down the right one.
                        rightColumn = true;
                        y = PAGE_TY + MARGIN;
                    }
                    double boxY = estimatedHeights == null ? PAGE_TY + MARGIN + slot * slotHeight : y;
                    String frameId = ctx.nextId("qfr");
                    Integer group = ctx.groupByQuestion.get(q.questionNumber());
                    // Space after the options: boxes are SINGLE_BOX_GAP apart; anything more is room inside the box.
                    Double afterOptions = format.spaceAfterOptions(q.questionNumber());
                    double bottomInset = afterOptions == null ? 0 : Math.max(0, afterOptions - SINGLE_BOX_GAP);
                    if (twoColumns) {
                        pageFrames.append(labelFrame(withBottomInset(textFrameXml(frameId, storyId, rightColumn ? RIGHT_COLUMN_X : PAGE_TX + MARGIN,
                                boxY, TWO_COLUMN_WIDTH, boxHeight), bottomInset), group));
                    } else {
                        pageFrames.append(labelFrame(withBottomInset(textFrameXml(frameId, storyId, PAGE_TX + MARGIN, boxY, FRAME_WIDTH, boxHeight),
                                bottomInset), group));
                    }
                    ctx.current = null;
                    y += boxHeight + SINGLE_BOX_GAP;
                }
                framesByPage.add(pageFrames.toString());
            }
        }

        for (int i = 0; i < roughWorkPages; i++) {
            String rwStoryId = ctx.nextId("rws");
            files.put("Stories/Story_" + rwStoryId + ".xml", roughWorkStoryXml(rwStoryId).getBytes(StandardCharsets.UTF_8));
            allStoryIds.add(rwStoryId);
            String rwFrameId = ctx.nextId("rwf");
            double rwY = PAGE_TY + MARGIN + (PAGE_HEIGHT - 2 * MARGIN) / 2 - 10;
            String rwFrame = textFrameXml(rwFrameId, rwStoryId, PAGE_TX + MARGIN, rwY, FRAME_WIDTH, 20);
            framesByPage.add(rwFrame);
        }

        int totalPages = framesByPage.size();
        String firstPageId = null;
        for (int i = 0; i < framesByPage.size(); i++) {
            String spreadId = ctx.nextId("spd");
            String pageId = ctx.nextId("pg");
            if (firstPageId == null) {
                firstPageId = pageId;
            }
            allSpreadIds.add(spreadId);
            double spreadTy = i * (PAGE_HEIGHT + SPREAD_Y_GAP);
            String spreadXml = spreadXml(spreadId, pageId, String.valueOf(i + 1), framesByPage.get(i), spreadTy, i + 1, totalPages > 1);
            files.put("Spreads/Spread_" + spreadId + ".xml", spreadXml.getBytes(StandardCharsets.UTF_8));
        }

        // --- designmap.xml: drop the real donor's stale Spread/Story registrations, add ours. ---
        String dm = new String(files.get("designmap.xml"), StandardCharsets.UTF_8);
        dm = dm.replaceAll("\\t?<idPkg:Spread src=\"Spreads/Spread_[^\"]*\" />\\n?", "");
        dm = dm.replace("\t<idPkg:Story src=\"Stories/Story_u12c.xml\" />\n", "");
        StringBuilder storyRegs = new StringBuilder();
        for (String sid : allStoryIds) {
            storyRegs.append("\t<idPkg:Story src=\"Stories/Story_").append(sid).append(".xml\" />\n");
        }
        if (storyRegs.length() > 0) {
            storyRegs.setLength(storyRegs.length() - 1);
        }
        StringBuilder spreadRegs = new StringBuilder();
        for (String sid : allSpreadIds) {
            spreadRegs.append("\t<idPkg:Spread src=\"Spreads/Spread_").append(sid).append(".xml\" />\n");
        }
        if (spreadRegs.length() > 0) {
            spreadRegs.setLength(spreadRegs.length() - 1);
        }
        dm = dm.replace("<idPkg:MasterSpread src=\"MasterSpreads/MasterSpread_ubb.xml\" />",
                "<idPkg:MasterSpread src=\"MasterSpreads/MasterSpread_ubb.xml\" />\n" + spreadRegs + "\n" + storyRegs);
        String newStoryList = "uf9 u10f u99 " + String.join(" ", allStoryIds);
        dm = dm.replaceAll("StoryList=\"[^\"]*\"", Matcher.quoteReplacement("StoryList=\"" + newStoryList + "\""));

        Matcher sectionMatcher = Pattern.compile("<Section Self=\"ub5\"[^>]*/?>").matcher(dm);
        if (!sectionMatcher.find()) {
            throw new IllegalStateException("Section ub5 not found — donor structure may have changed");
        }
        String oldSection = sectionMatcher.group(0);
        String newSection = oldSection.replaceAll("Length=\"\\d+\"", "Length=\"" + totalPages + "\"");
        newSection = newSection.replaceAll("AlternateLayoutLength=\"\\d+\"", "AlternateLayoutLength=\"" + totalPages + "\"");
        newSection = newSection.replaceAll("PageStart=\"[^\"]*\"", Matcher.quoteReplacement("PageStart=\"" + firstPageId + "\""));
        dm = dm.replace(oldSection, newSection);

        files.put("designmap.xml", dm.getBytes(StandardCharsets.UTF_8));

        return writeIdmlZip(files);
    }

    // === paragraph/story/frame/spread builders — literal port of the Python string templates ===

    /** Superscripts/subscripts become InDesign Position runs — see {@link IdmlRichText}. Each option's
     * "(X)\t" label opens a plain run, as jumbling's option reorder expects. */
    private static String optionsParagraph(Ctx ctx, String style, List<String> options) {
        List<IdmlRichText.Piece> pieces = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            if (i > 0) {
                pieces.add(IdmlRichText.Piece.lineBreak());
            }
            char label = (char) ('A' + i);
            IdmlRichText.append(pieces, List.of(new IdmlRichText.Piece("(" + label + ")\t", IdmlRichText.Position.NORMAL)));
            IdmlRichText.append(pieces, IdmlRichText.pieces(options.get(i)));
        }
        // Every option is its own paragraph (<Br /> ends a paragraph): its space after is the space between options.
        return "\t\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/" + style + "\" LeftIndent=\"20\" FirstLineIndent=\"-20\" SpaceBefore=\"0\" SpaceAfter=\"" + formatPoints(ctx.format.between()) + "\">\n"
                + IdmlRichText.render(pieces, ctx.textAttributes(isOtherColumn(style)), ctx.textProperties(isOtherColumn(style)), "\t\t\t\t")
                + "\t\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" PointSize=\"3\">\n"
                + "\t\t\t\t\t<Br />\n"
                + "\t\t\t\t</CharacterStyleRange>\n"
                + "\t\t\t</ParagraphStyleRange>\n";
    }

    private static String imagePlaceholderXml(Ctx ctx) {
        String rectId = ctx.nextId("rct");
        return "\t\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\">\n"
                + "\t\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\">\n"
                + "\t\t\t\t\t<Rectangle Self=\"" + rectId + "\" ContentType=\"GraphicType\" StoryTitle=\"$ID/\" GradientFillStart=\"0 0\" GradientFillLength=\"0\" GradientFillAngle=\"0\" GradientStrokeStart=\"0 0\" GradientStrokeLength=\"0\" GradientStrokeAngle=\"0\" Locked=\"false\" LocalDisplaySetting=\"Default\" GradientFillHiliteLength=\"0\" GradientFillHiliteAngle=\"0\" GradientStrokeHiliteLength=\"0\" GradientStrokeHiliteAngle=\"0\" AppliedObjectStyle=\"ObjectStyle/$ID/[None]\" Visible=\"true\" Name=\"$ID/\" ItemTransform=\"1 0 0 1 60 0\">\n"
                + "\t\t\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t\t\t<PathGeometry>\n"
                + "\t\t\t\t\t\t\t\t<GeometryPathType PathOpen=\"false\">\n"
                + "\t\t\t\t\t\t\t\t\t<PathPointArray>\n"
                + "\t\t\t\t\t\t\t\t\t\t<PathPointType Anchor=\"-60 0\" LeftDirection=\"-60 0\" RightDirection=\"-60 0\" />\n"
                + "\t\t\t\t\t\t\t\t\t\t<PathPointType Anchor=\"-60 " + IMAGE_BOX_HEIGHT + "\" LeftDirection=\"-60 " + IMAGE_BOX_HEIGHT + "\" RightDirection=\"-60 " + IMAGE_BOX_HEIGHT + "\" />\n"
                + "\t\t\t\t\t\t\t\t\t\t<PathPointType Anchor=\"60 " + IMAGE_BOX_HEIGHT + "\" LeftDirection=\"60 " + IMAGE_BOX_HEIGHT + "\" RightDirection=\"60 " + IMAGE_BOX_HEIGHT + "\" />\n"
                + "\t\t\t\t\t\t\t\t\t\t<PathPointType Anchor=\"60 0\" LeftDirection=\"60 0\" RightDirection=\"60 0\" />\n"
                + "\t\t\t\t\t\t\t\t\t</PathPointArray>\n"
                + "\t\t\t\t\t\t\t\t</GeometryPathType>\n"
                + "\t\t\t\t\t\t\t</PathGeometry>\n"
                + "\t\t\t\t\t\t</Properties>\n"
                + "\t\t\t\t\t\t<AnchoredObjectSetting AnchoredPosition=\"Inline\" AnchorYoffset=\"0\" />\n"
                + "\t\t\t\t\t\t<TextWrapPreference Inverse=\"false\" ApplyToMasterPageOnly=\"false\" TextWrapSide=\"BothSides\" TextWrapMode=\"None\">\n"
                + "\t\t\t\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t\t\t\t<TextWrapOffset Top=\"0\" Left=\"0\" Bottom=\"0\" Right=\"0\" />\n"
                + "\t\t\t\t\t\t\t</Properties>\n"
                + "\t\t\t\t\t\t</TextWrapPreference>\n"
                + "\t\t\t\t\t</Rectangle>\n"
                + "\t\t\t\t</CharacterStyleRange>\n"
                + "\t\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" PointSize=\"3\">\n"
                + "\t\t\t\t\t<Br />\n"
                + "\t\t\t\t</CharacterStyleRange>\n"
                + "\t\t\t</ParagraphStyleRange>\n";
    }

    /** "{qnum}.\t" opens a plain run, so import and jumbling find the question number where they look for it. */
    private static List<IdmlRichText.Piece> stemPieces(String qnum, String text) {
        List<IdmlRichText.Piece> pieces = new ArrayList<>();
        IdmlRichText.append(pieces, List.of(new IdmlRichText.Piece(qnum + ".\t", IdmlRichText.Position.NORMAL)));
        IdmlRichText.append(pieces, IdmlRichText.pieces(text));
        return pieces;
    }

    /** The Hindi column's paragraph styles (in a bilingual paper they take the Hindi size). */
    private static boolean isOtherColumn(String style) {
        return "Number Hindi".equals(style) || "Option Hindi Style".equals(style);
    }

    private static String stemParagraph(Ctx ctx, String style, String qnum, String text, double spaceAfter) {
        return "\t\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/" + style + "\" LeftIndent=\"24\" FirstLineIndent=\"-24\" SpaceAfter=\"" + formatPoints(spaceAfter) + "\" BulletsAndNumberingListType=\"NoList\">\n"
                + IdmlRichText.render(stemPieces(qnum, text), ctx.textAttributes(isOtherColumn(style)), ctx.textProperties(isOtherColumn(style)), "\t\t\t\t")
                + "\t\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" PointSize=\"3\">\n"
                + "\t\t\t\t\t<Br />\n"
                + "\t\t\t\t</CharacterStyleRange>\n"
                + "\t\t\t</ParagraphStyleRange>\n";
    }

    private static String stemOptionsStoryXml(Ctx ctx, String storyId, String qnum, String stemStyle, String optionsStyle,
                                               String stemText, List<String> options, boolean hasImage) {
        return stemOptionsStoryXml(ctx, storyId, qnum, stemStyle, optionsStyle, stemText, options, hasImage, null);
    }

    /** {@code heading}: printed above the question in the heading layout — nothing at all when null. */
    private static String stemOptionsStoryXml(Ctx ctx, String storyId, String qnum, String stemStyle, String optionsStyle,
                                               String stemText, List<String> options, boolean hasImage, String heading) {
        String imageBlock = hasImage ? imagePlaceholderXml(ctx) : "";
        String headingBlock = heading == null || heading.isBlank() ? "" : groupHeadingParagraph(heading, true);
        String body = headingBlock + stemParagraph(ctx, stemStyle, qnum, stemText, ctx.afterQuestion()) + imageBlock
                + optionsParagraph(ctx, optionsStyle, options);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Story xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Story Self=\"" + storyId + "\" AppliedTOCStyle=\"n\" UserText=\"true\" IsEndnoteStory=\"false\" TrackChanges=\"false\" StoryTitle=\"$ID/\" AppliedNamedGrid=\"n\">\n"
                + "\t\t<StoryPreference OpticalMarginAlignment=\"false\" OpticalMarginSize=\"12\" FrameType=\"TextFrameType\" StoryOrientation=\"Horizontal\" StoryDirection=\"LeftToRightDirection\" />\n"
                + "\t\t<InCopyExportOption IncludeGraphicProxies=\"true\" IncludeAllResources=\"false\" />\n"
                + body
                + "\t</Story>\n"
                + "</idPkg:Story>\n";
    }

    /** {@code stylesXml} with one paragraph style's font replaced. */
    private static String withStyleFont(String stylesXml, String style, String font) {
        Pattern pattern = Pattern.compile("(<ParagraphStyle Self=\"ParagraphStyle/" + Pattern.quote(style)
                + "\"(?:(?!</ParagraphStyle>).)*?<AppliedFont type=\"string\">)[^<]*(</AppliedFont>)", Pattern.DOTALL);
        Matcher matcher = pattern.matcher(stylesXml);
        if (!matcher.find()) {
            throw new IllegalStateException("Template style '" + style + "' has no font to set");
        }
        return matcher.replaceFirst(Matcher.quoteReplacement(matcher.group(1) + font + matcher.group(2)));
    }

    /** True if any of the texts has Devanagari letters (Hindi, Marathi…). */
    static boolean hasDevanagari(String text, List<String> more) {
        StringBuilder all = new StringBuilder(text == null ? "" : text);
        if (more != null) {
            more.forEach(t -> all.append(t == null ? "" : t));
        }
        return all.codePoints().anyMatch(cp -> (cp >= 0x0900 && cp <= 0x097F) || (cp >= 0xA8E0 && cp <= 0xA8FF));
    }

    /** "12" for 12.0, "11.5", "15.33" — point sizes as InDesign writes them. */
    static String formatPoints(double points) {
        double rounded = Math.round(points * 100) / 100.0;
        return rounded == Math.rint(rounded) ? Long.toString((long) rounded) : Double.toString(rounded);
    }

    /** "6" for 6.0 — so the standard layout's XML stays exactly as before decimal insets existed. */
    private static String formatInset(double inset) {
        return inset == Math.rint(inset) ? Long.toString((long) inset) : Double.toString(inset);
    }

    /** A heading paragraph (bold, own style); line breaks in the text become line breaks.
     * {@code endParagraph} closes it with a paragraph break — needed when the question text follows
     * in the same story (single language), not when it is alone in its table cell. */
    private static String groupHeadingParagraph(String text, boolean endParagraph) {
        List<IdmlRichText.Piece> pieces = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                pieces.add(IdmlRichText.Piece.lineBreak());
            }
            IdmlRichText.append(pieces, IdmlRichText.pieces(lines[i]));
        }
        if (endParagraph) {
            pieces.add(IdmlRichText.Piece.lineBreak());
        }
        // The heading style is in Adobe Devanagari (it serves both columns); English headings get Minion Pro.
        String font = hasDevanagari(text, null) ? "" : "<AppliedFont type=\"string\">" + ENGLISH_FONT + "</AppliedFont>";
        return "\t\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/" + GROUP_HEADING_STYLE + "\">\n"
                + IdmlRichText.render(pieces, "", font, "\t\t\t\t")
                + "\t\t\t</ParagraphStyleRange>\n";
    }

    /** An empty heading row's content: the heading style at a hair's size, so the row collapses
     * yet a typesetter who clicks into it types a heading in the right style (and resizes it). */
    private static String emptyHeadingParagraph() {
        return "\t\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/" + GROUP_HEADING_STYLE + "\" SpaceBefore=\"0\" SpaceAfter=\"0\">\n"
                + "\t\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" PointSize=\"" + EMPTY_HEADING_POINT_SIZE + "\">\n"
                + "\t\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t\t<Leading type=\"unit\">" + EMPTY_HEADING_POINT_SIZE + "</Leading>\n"
                + "\t\t\t\t\t</Properties>\n"
                + "\t\t\t\t</CharacterStyleRange>\n"
                + "\t\t\t</ParagraphStyleRange>\n";
    }

    /** Adds the "Group Heading" paragraph style — bold, in the same Devanagari-capable font as the
     * question styles, with the world-ready composer so Hindi/Marathi headings shape correctly. */
    private static String withGroupHeadingStyle(String stylesXml, double fontSize) {
        String style = "\t\t<ParagraphStyle Self=\"ParagraphStyle/" + GROUP_HEADING_STYLE + "\" Name=\"" + GROUP_HEADING_STYLE
                + "\" Imported=\"false\" NextStyle=\"ParagraphStyle/" + GROUP_HEADING_STYLE + "\" SplitDocument=\"false\" EmitCss=\"true\""
                + " IncludeClass=\"true\" ExtendedKeyboardShortcut=\"0 0 0\" EpubAriaRole=\"\" EmptyNestedStyles=\"true\" EmptyLineStyles=\"true\""
                + " EmptyGrepStyles=\"true\" KeyboardShortcut=\"0 0\" FontStyle=\"Bold\" PointSize=\"" + formatPoints(fontSize) + "\""
                + " Composer=\"HL Composer Optyca\" Justification=\"LeftAlign\" SpaceBefore=\"2\" SpaceAfter=\"2\" BulletsAndNumberingListType=\"NoList\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<BasedOn type=\"string\">$ID/[No paragraph style]</BasedOn>\n"
                + "\t\t\t\t<PreviewColor type=\"enumeration\">Nothing</PreviewColor>\n"
                + "\t\t\t\t<Leading type=\"unit\">" + formatPoints(15 * fontSize / FONT_SIZE) + "</Leading>\n"
                + "\t\t\t\t<AppliedFont type=\"string\">Adobe Devanagari</AppliedFont>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t</ParagraphStyle>\n";
        int close = stylesXml.indexOf("</RootParagraphStyleGroup>");
        if (close < 0) {
            throw new IllegalStateException("Template styles have no paragraph style group");
        }
        return stylesXml.substring(0, close) + style + "\t" + stylesXml.substring(close);
    }

    private static String tableCellXml(String cellId, String name, String body, int topInset, int bottomInset) {
        return tableCellXml(cellId, name, body, topInset, bottomInset, "");
    }

    /** No printed lines in the question table: every cell edge is 0 pt (InDesign's Basic Table draws
     * 1 pt black lines by default). Questions are kept apart by the cells' spacing. */
    private static final String NO_CELL_LINES = " TopEdgeStrokeWeight=\"0\" BottomEdgeStrokeWeight=\"0\""
            + " LeftEdgeStrokeWeight=\"0\" RightEdgeStrokeWeight=\"0\"";

    /** {@code extraAttributes}: further cell attributes — empty for every cell today. */
    private static String tableCellXml(String cellId, String name, String body, double topInset, double bottomInset,
                                       String extraAttributes) {
        return "\t\t\t\t\t<Cell Self=\"" + cellId + "\" Name=\"" + name + "\"" + extraAttributes + NO_CELL_LINES + " RowSpan=\"1\" ColumnSpan=\"1\" CellType=\"TextTypeCell\" TextTopInset=\"" + formatInset(topInset) + "\" TextLeftInset=\"6\" TextBottomInset=\"" + formatInset(bottomInset) + "\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" AppliedCellStyle=\"CellStyle/$ID/[None]\" AppliedCellStylePriority=\"0\" LeftInset=\"6\" TopInset=\"" + formatInset(topInset) + "\" RightInset=\"6\" BottomInset=\"" + formatInset(bottomInset) + "\" ClipContentToCell=\"false\">\n"
                + body
                + "\t\t\t\t\t</Cell>\n";
    }

    private enum RowType { HEADING, STEM, IMAGE, OPTIONS, MERGED }

    /** The label key a question's group is stored under (InDesign: extractLabel("qpaperqcGroup")). */
    static final String GROUP_LABEL_KEY = "qpaperqcGroup";

    private static String groupLabel(Integer group, String indent) {
        return indent + "<Label>\n" + indent + "\t<KeyValuePair Key=\"" + GROUP_LABEL_KEY + "\" Value=\"" + group + "\" />\n"
                + indent + "</Label>\n";
    }

    /** Labels every cell written from {@code from} on (one question's rows) with the question's group. */
    private static void labelCells(StringBuilder cells, int from, Integer group) {
        if (group == null) {
            return;
        }
        String labelled = cells.substring(from).replaceAll("(<Cell [^>]*>\n)",
                "$1\t\t\t\t\t\t<Properties>\n" + java.util.regex.Matcher.quoteReplacement(groupLabel(group, "\t\t\t\t\t\t\t"))
                        + "\t\t\t\t\t\t</Properties>\n");
        cells.replace(from, cells.length(), labelled);
    }

    /** A question box with {@code inset} points of room below its text (the box's bottom inset). */
    private static String withBottomInset(String frameXml, double inset) {
        if (inset <= 0) {
            return frameXml;
        }
        String list = "\t\t\t\t\t<InsetSpacing type=\"list\">\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n";
        int at = frameXml.indexOf(list);
        if (at < 0) {
            throw new IllegalStateException("Question box has no inset spacing to set");
        }
        String withInset = list.replaceFirst("(?s)((?:.*?</ListItem>\\n){2}\\t*<ListItem type=\"unit\">)0", "$1" + formatPoints(inset));
        return frameXml.substring(0, at) + withInset + frameXml.substring(at + list.length());
    }

    /** A question box labelled with the question's group (unchanged when it has none). */
    private static String labelFrame(String frameXml, Integer group) {
        if (group == null) {
            return frameXml;
        }
        int close = frameXml.indexOf("\t\t\t</Properties>\n");
        return frameXml.substring(0, close) + groupLabel(group, "\t\t\t\t") + frameXml.substring(close);
    }

    /** How many of a page's questions go down the left column: as many as fit, in order (the planner
     * made sure the rest fit down the right). */
    static int leftColumnCount(List<Double> heights) {
        int count = 0;
        double used = 0;
        for (double h : heights) {
            if (count > 0 && used + h > IdmlPagePlanner.CAPACITY) {
                break;
            }
            used += h;
            count++;
        }
        return count;
    }

    /**
     * One column of a two-column single-language page: a one-column table, one row per question (text
     * and options together), or text / image / options rows for a question with an image — the bilingual
     * table with one language. Devanagari questions get the Hindi styles, English ones the English styles.
     */
    private static String singleColumnTableStoryXml(Ctx ctx, String storyId, String tableId, double colWidth,
                                                    List<Question> questions, List<GroupHeading> headings) {
        List<RowType> rowTypes = new ArrayList<>();
        StringBuilder cells = new StringBuilder();
        int rowIdx = 0;
        for (int qi = 0; qi < questions.size(); qi++) {
            Question q = questions.get(qi);
            int questionCellsFrom = cells.length();
            ctx.current = q.questionNumber();
            boolean devanagari = hasDevanagari(q.stemEn(), q.optionsEn());
            String stemStyle = devanagari ? "Number Hindi" : "number";
            String optionsStyle = devanagari ? "Option Hindi Style" : "English";
            if (headings != null) {
                GroupHeading heading = headings.get(qi);
                String text = heading == null ? null : heading.english();
                boolean filled = text != null && !text.isBlank();
                int headingRow = rowIdx++;
                rowTypes.add(RowType.HEADING);
                cells.append(tableCellXml(ctx.nextId("tci"), "0:" + headingRow,
                        filled ? groupHeadingParagraph(text, false) : emptyHeadingParagraph(), filled ? 5 : 0, filled ? 6 : 0, ""));
            }
            if (!q.hasImage()) {
                int row = rowIdx++;
                rowTypes.add(RowType.MERGED);
                cells.append(tableCellXml(ctx.nextId("tci"), "0:" + row,
                        stemParagraph(ctx, stemStyle, q.questionNumber(), q.stemEn(), ctx.afterQuestion())
                                + optionsParagraph(ctx, optionsStyle, q.optionsEn()), 6, ctx.afterOptionsInset(), ""));
                labelCells(cells, questionCellsFrom, ctx.groupByQuestion.get(q.questionNumber()));
                continue;
            }
            int stemRow = rowIdx++;
            rowTypes.add(RowType.STEM);
            cells.append(tableCellXml(ctx.nextId("tci"), "0:" + stemRow, stemParagraph(ctx, stemStyle, q.questionNumber(), q.stemEn(),
                    ctx.afterQuestion()), 6, 2));
            int imageRow = rowIdx++;
            rowTypes.add(RowType.IMAGE);
            cells.append(tableCellXml(ctx.nextId("tci"), "0:" + imageRow, imagePlaceholderXml(ctx), 2, 2));
            int optionsRow = rowIdx++;
            rowTypes.add(RowType.OPTIONS);
            cells.append(tableCellXml(ctx.nextId("tci"), "0:" + optionsRow, optionsParagraph(ctx, optionsStyle, q.optionsEn()), 6,
                    ctx.afterOptionsInset(), ""));
            labelCells(cells, questionCellsFrom, ctx.groupByQuestion.get(q.questionNumber()));
        }
        StringBuilder rowsXml = new StringBuilder();
        for (int i = 0; i < rowIdx; i++) {
            if (i > 0) {
                rowsXml.append("\n");
            }
            rowsXml.append("\t\t\t\t\t<Row Self=\"").append(ctx.nextId("trw")).append("\" Name=\"").append(i)
                    .append("\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" MinimumHeight=\"")
                    .append(rowTypes.get(i) == RowType.HEADING ? HEADING_ROW_MIN_HEIGHT : String.valueOf(rowHeight(rowTypes.get(i))))
                    .append("\" />");
        }
        if (rowIdx == 0) {
            // An empty column: one blank, nearly flat row (a table can't have none).
            rowsXml.append("\t\t\t\t\t<Row Self=\"").append(ctx.nextId("trw")).append("\" Name=\"0\" TextTopInset=\"0\" TextLeftInset=\"6\""
                    + " TextBottomInset=\"0\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" MinimumHeight=\"1\" />");
            cells.append(tableCellXml(ctx.nextId("tci"), "0:0", "\t\t\t\t\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\" PointSize=\"0.1\">"
                    + "<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" PointSize=\"0.1\"/></ParagraphStyleRange>\n", 0, 0));
            rowIdx = 1;
        }
        String columnsXml = "\t\t\t\t\t<Column Self=\"" + tableId + "Column0\" Name=\"0\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" SingleColumnWidth=\"" + colWidth + "\" />";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Story xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Story Self=\"" + storyId + "\" AppliedTOCStyle=\"n\" UserText=\"true\" IsEndnoteStory=\"false\" TrackChanges=\"false\" StoryTitle=\"$ID/\" AppliedNamedGrid=\"n\">\n"
                + "\t\t<StoryPreference OpticalMarginAlignment=\"false\" OpticalMarginSize=\"12\" FrameType=\"TextFrameType\" StoryOrientation=\"Horizontal\" StoryDirection=\"LeftToRightDirection\" />\n"
                + "\t\t<InCopyExportOption IncludeGraphicProxies=\"true\" IncludeAllResources=\"false\" />\n"
                + "\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\">\n"
                + "\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\">\n"
                + "\t\t\t\t<Table Self=\"" + tableId + "\" HeaderRowCount=\"0\" FooterRowCount=\"0\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" BodyRowCount=\"" + rowIdx + "\" ColumnCount=\"1\" AppliedTableStyle=\"TableStyle/$ID/[Basic Table]\" TopBorderStrokeWeight=\"0\" BottomBorderStrokeWeight=\"0\" LeftBorderStrokeWeight=\"0\" RightBorderStrokeWeight=\"0\" TableDirection=\"LeftToRightDirection\" LeftInset=\"6\" TopInset=\"6\" RightInset=\"6\" BottomInset=\"6\">\n"
                + rowsXml + "\n"
                + columnsXml + "\n"
                + cells
                + "\t\t\t\t</Table>\n"
                + "\t\t\t</CharacterStyleRange>\n"
                + "\t\t</ParagraphStyleRange>\n"
                + "\t</Story>\n"
                + "</idPkg:Story>\n";
    }

    private static int rowHeight(RowType type) {
        return switch (type) {
            case HEADING -> 0; // written as HEADING_ROW_MIN_HEIGHT
            case STEM -> STEM_ROW_HEIGHT;
            case IMAGE -> IMAGE_ROW_HEIGHT;
            case OPTIONS -> OPTIONS_ROW_HEIGHT;
            case MERGED -> STEM_ROW_HEIGHT + OPTIONS_ROW_HEIGHT;
        };
    }

    /**
     * TWO_ROW: stem row, optional dedicated image row, options row — every question, regardless
     * of image, keeps stem and options in separate rows so both columns' options always share a
     * top edge (the original reason Two Row was introduced).
     * ONE_ROW: stem+options merged into a single cell for questions with no image (the "compact"
     * case, matching the original one-row layout exactly); a question WITH an image still gets a
     * dedicated image row for the same alignment guarantee proven for Two Row — this specific
     * combination (One Row + image) was not validated via a real round-trip during this session
     * and should be checked before relying on it.
     */
    private static String bilingualTableStoryXml(Ctx ctx, String storyId, String tableId, double colWidth,
                                                  List<Question> questions, RowFormat rowFormat,
                                                  List<GroupHeading> headings) {
        List<RowType> rowTypes = new ArrayList<>();
        StringBuilder cells = new StringBuilder();
        int rowIdx = 0;

        for (int qi = 0; qi < questions.size(); qi++) {
            Question q = questions.get(qi);
            int questionCellsFrom = cells.length();
            ctx.current = q.questionNumber();
            String qnum = q.questionNumber();
            if (headings != null) {
                // Heading row on top of every question: filled where a section/passage starts,
                // collapsed elsewhere. No line between it and its question, so they read as one.
                GroupHeading heading = headings.get(qi);
                int headingRow = rowIdx++;
                rowTypes.add(RowType.HEADING);
                String noLineBelow = ""; // no cell has lines now (NO_CELL_LINES)
                for (int col = 0; col < 2; col++) {
                    String text = heading == null ? null : col == 0 ? heading.english() : heading.other();
                    boolean filled = text != null && !text.isBlank();
                    cells.append(tableCellXml(ctx.nextId("tci"), col + ":" + headingRow,
                            filled ? groupHeadingParagraph(text, false) : emptyHeadingParagraph(),
                            filled ? 5 : 0, filled ? 6 : 0, noLineBelow));
                }
            }
            if (rowFormat == RowFormat.ONE_ROW && !q.hasImage()) {
                int mergedRow = rowIdx++;
                rowTypes.add(RowType.MERGED);
                String enBody = stemParagraph(ctx, "number", qnum, q.stemEn(), ctx.afterQuestion()) + optionsParagraph(ctx, "English", q.optionsEn());
                String hiBody = stemParagraph(ctx, "Number Hindi", qnum, q.stemHi(), ctx.afterQuestion())
                        + optionsParagraph(ctx, "Option Hindi Style", q.optionsHi());
                cells.append(tableCellXml(ctx.nextId("tci"), "0:" + mergedRow, enBody, 6, ctx.afterOptionsInset(), ""));
                cells.append(tableCellXml(ctx.nextId("tci"), "1:" + mergedRow, hiBody, 6, ctx.afterOptionsInset(), ""));
                labelCells(cells, questionCellsFrom, ctx.groupByQuestion.get(qnum));
                continue;
            }

            int stemRow = rowIdx++;
            rowTypes.add(RowType.STEM);
            double stemBottomInset = q.hasImage() ? 2 : 6;
            double optionsTopInset = 6;
            double stemSpaceAfter = ctx.afterQuestion();
            Double ownAfterQuestion = ctx.ownAfterQuestion();
            if (ownAfterQuestion != null && !q.hasImage()) {
                // The text and options rows: the gap is the text's space after plus both cells' padding (standard 1 + 6 + 6).
                double rowsPadding = Math.min(12, ownAfterQuestion);
                stemBottomInset = rowsPadding / 2;
                optionsTopInset = rowsPadding / 2;
                stemSpaceAfter = ownAfterQuestion - rowsPadding;
            }
            String enStem = stemParagraph(ctx, "number", qnum, q.stemEn(), stemSpaceAfter);
            String hiStem = stemParagraph(ctx, "Number Hindi", qnum, q.stemHi(), stemSpaceAfter);
            cells.append(tableCellXml(ctx.nextId("tci"), "0:" + stemRow, enStem, 6, stemBottomInset, ""));
            cells.append(tableCellXml(ctx.nextId("tci"), "1:" + stemRow, hiStem, 6, stemBottomInset, ""));

            if (q.hasImage()) {
                int imageRow = rowIdx++;
                rowTypes.add(RowType.IMAGE);
                cells.append(tableCellXml(ctx.nextId("tci"), "0:" + imageRow, imagePlaceholderXml(ctx), 2, 2));
                cells.append(tableCellXml(ctx.nextId("tci"), "1:" + imageRow, imagePlaceholderXml(ctx), 2, 2));
            }

            int optionsRow = rowIdx++;
            rowTypes.add(RowType.OPTIONS);
            String enOpts = optionsParagraph(ctx, "English", q.optionsEn());
            String hiOpts = optionsParagraph(ctx, "Option Hindi Style", q.optionsHi());
            cells.append(tableCellXml(ctx.nextId("tci"), "0:" + optionsRow, enOpts, optionsTopInset, ctx.afterOptionsInset(), ""));
            cells.append(tableCellXml(ctx.nextId("tci"), "1:" + optionsRow, hiOpts, optionsTopInset, ctx.afterOptionsInset(), ""));
            labelCells(cells, questionCellsFrom, ctx.groupByQuestion.get(qnum));
        }

        int totalRows = rowIdx;
        StringBuilder rowsXml = new StringBuilder();
        for (int i = 0; i < totalRows; i++) {
            if (i > 0) {
                rowsXml.append("\n");
            }
            rowsXml.append("\t\t\t\t\t<Row Self=\"").append(ctx.nextId("trw")).append("\" Name=\"").append(i)
                    .append("\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" MinimumHeight=\"")
                    .append(rowTypes.get(i) == RowType.HEADING ? HEADING_ROW_MIN_HEIGHT : String.valueOf(rowHeight(rowTypes.get(i))))
                    .append("\" />");
        }
        String columnsXml = "\t\t\t\t\t<Column Self=\"" + tableId + "Column0\" Name=\"0\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" SingleColumnWidth=\"" + colWidth + "\" />\n"
                + "\t\t\t\t\t<Column Self=\"" + tableId + "Column1\" Name=\"1\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" SingleColumnWidth=\"" + colWidth + "\" />";

        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Story xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Story Self=\"" + storyId + "\" AppliedTOCStyle=\"n\" UserText=\"true\" IsEndnoteStory=\"false\" TrackChanges=\"false\" StoryTitle=\"$ID/\" AppliedNamedGrid=\"n\">\n"
                + "\t\t<StoryPreference OpticalMarginAlignment=\"false\" OpticalMarginSize=\"12\" FrameType=\"TextFrameType\" StoryOrientation=\"Horizontal\" StoryDirection=\"LeftToRightDirection\" />\n"
                + "\t\t<InCopyExportOption IncludeGraphicProxies=\"true\" IncludeAllResources=\"false\" />\n"
                + "\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\">\n"
                + "\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\">\n"
                + "\t\t\t\t<Table Self=\"" + tableId + "\" HeaderRowCount=\"0\" FooterRowCount=\"0\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" ClipContentToTextCell=\"false\" BodyRowCount=\"" + totalRows + "\" ColumnCount=\"2\" AppliedTableStyle=\"TableStyle/$ID/[Basic Table]\" TopBorderStrokeWeight=\"0\" BottomBorderStrokeWeight=\"0\" LeftBorderStrokeWeight=\"0\" RightBorderStrokeWeight=\"0\" TableDirection=\"LeftToRightDirection\" LeftInset=\"6\" TopInset=\"6\" RightInset=\"6\" BottomInset=\"6\">\n"
                + rowsXml + "\n"
                + columnsXml + "\n"
                + cells
                + "\t\t\t\t</Table>\n"
                + "\t\t\t</CharacterStyleRange>\n"
                + "\t\t</ParagraphStyleRange>\n"
                + "\t</Story>\n"
                + "</idPkg:Story>\n";
    }

    /**
     * The page's text frame auto-sizes its height to the table, anchored at its TOP — so a page with
     * fewer questions (the last one) keeps its table at the top margin. Anchored at the centre, as
     * it once was, InDesign shrank the frame towards the middle and the last page's table floated
     * there.
     */
    private static String textFrameXml(String frameId, String parentStory, double x, double y, double width, double height) {
        return "\t\t<TextFrame Self=\"" + frameId + "\" ParentStory=\"" + parentStory + "\" PreviousTextFrame=\"n\" NextTextFrame=\"n\" ContentType=\"TextType\" ParentInterfaceChangeCount=\"\" TargetInterfaceChangeCount=\"\" LastUpdatedInterfaceChangeCount=\"\" OverriddenPageItemProps=\"\" BeforeGroupingLayerPosition=\"-1\" HorizontalLayoutConstraints=\"FlexibleDimension FixedDimension FlexibleDimension\" VerticalLayoutConstraints=\"FlexibleDimension FixedDimension FlexibleDimension\" FlexItemWidthMode=\"FlexFixed\" FlexItemHeightMode=\"FlexFixed\" GradientFillStart=\"0 0\" GradientFillLength=\"0\" GradientFillAngle=\"0\" GradientStrokeStart=\"0 0\" GradientStrokeLength=\"0\" GradientStrokeAngle=\"0\" ItemLayer=\"" + LAYER + "\" Locked=\"false\" LocalDisplaySetting=\"Default\" GradientFillHiliteLength=\"0\" GradientFillHiliteAngle=\"0\" GradientStrokeHiliteLength=\"0\" GradientStrokeHiliteAngle=\"0\" AppliedObjectStyle=\"ObjectStyle/$ID/[Normal Text Frame]\" Visible=\"true\" Name=\"$ID/\" ItemTransform=\"1 0 0 1 " + x + " " + y + "\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<PathGeometry>\n"
                + "\t\t\t\t\t<GeometryPathType PathOpen=\"false\">\n"
                + "\t\t\t\t\t\t<PathPointArray>\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 0\" LeftDirection=\"0 0\" RightDirection=\"0 0\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 " + height + "\" LeftDirection=\"0 " + height + "\" RightDirection=\"0 " + height + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + width + " " + height + "\" LeftDirection=\"" + width + " " + height + "\" RightDirection=\"" + width + " " + height + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + width + " 0\" LeftDirection=\"" + width + " 0\" RightDirection=\"" + width + " 0\" />\n"
                + "\t\t\t\t\t\t</PathPointArray>\n"
                + "\t\t\t\t\t</GeometryPathType>\n"
                + "\t\t\t\t</PathGeometry>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t\t<TextFramePreference TextColumnCount=\"1\" TextColumnFixedWidth=\"" + width + "\" TextColumnMaxWidth=\"0\" AutoSizingType=\"HeightOnly\" AutoSizingReferencePoint=\"TopCenterPoint\" UseMinimumHeightForAutoSizing=\"false\" MinimumHeightForAutoSizing=\"0\" UseMinimumWidthForAutoSizing=\"false\" MinimumWidthForAutoSizing=\"0\" UseNoLineBreaksForAutoSizing=\"false\">\n"
                + "\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t<InsetSpacing type=\"list\">\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n"
                + "\t\t\t\t\t</InsetSpacing>\n"
                + "\t\t\t\t</Properties>\n"
                + "\t\t\t</TextFramePreference>\n"
                + "\t\t\t<TextWrapPreference Inverse=\"false\" ApplyToMasterPageOnly=\"false\" TextWrapSide=\"BothSides\" TextWrapMode=\"None\">\n"
                + "\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t<TextWrapOffset Top=\"0\" Left=\"0\" Bottom=\"0\" Right=\"0\" />\n"
                + "\t\t\t\t</Properties>\n"
                + "\t\t\t</TextWrapPreference>\n"
                + "\t\t\t<ObjectExportOption EpubType=\"$ID/\" SizeType=\"DefaultSize\" CustomSize=\"$ID/\" PreserveAppearanceFromLayout=\"PreserveAppearanceDefault\" EpubAriaRole=\"$ID/\" EpubAriaLabel=\"$ID/\" EpubAriaLabelSourceType=\"AutomaticARIALabel\" AltTextGenerationError=\"false\" AltTextCropSyncRect=\"\" AIGeneratedAltText=\"false\" AltTextSourceType=\"SourceXMLStructure\" ActualTextSourceType=\"SourceXMLStructure\" CustomAltText=\"$ID/\" CustomActualText=\"$ID/\" ApplyTagType=\"TagFromStructure\" ImageConversionType=\"JPEG\" ImageExportResolution=\"Ppi300\" GIFOptionsPalette=\"AdaptivePalette\" GIFOptionsInterlaced=\"true\" JPEGOptionsQuality=\"High\" JPEGOptionsFormat=\"BaselineEncoding\" ImageAlignment=\"AlignLeft\" ImageSpaceBefore=\"0\" ImageSpaceAfter=\"0\" UseImagePageBreak=\"false\" ImagePageBreak=\"PageBreakBefore\" CustomImageAlignment=\"false\" SpaceUnit=\"CssPixel\" CustomLayout=\"false\" CustomLayoutType=\"AlignmentAndSpacing\">\n"
                + "\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t<AltMetadataProperty NamespacePrefix=\"$ID/\" PropertyPath=\"$ID/\" />\n"
                + "\t\t\t\t\t<ActualMetadataProperty NamespacePrefix=\"$ID/\" PropertyPath=\"$ID/\" />\n"
                + "\t\t\t\t</Properties>\n"
                + "\t\t\t</ObjectExportOption>\n"
                + "\t\t</TextFrame>\n";
    }

    private static String spreadXml(String spreadId, String pageId, String pageName, String framesXml,
                                     double spreadTy, int pageNumber, boolean multiPage) {
        String longItems = multiPage
                ? "<ListItem type=\"long\">" + pageNumber + "</ListItem>\n\t\t\t\t\t<ListItem type=\"long\">" + pageNumber + "</ListItem>"
                : "<ListItem type=\"long\">" + pageNumber + "</ListItem>";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Spread xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Spread Self=\"" + spreadId + "\" FlattenerOverride=\"Default\" SpreadHidden=\"false\" AllowPageShuffle=\"true\" ItemTransform=\"1 0 0 1 0 " + spreadTy + "\" ShowMasterItems=\"true\" PageCount=\"1\" BindingLocation=\"0\" PageTransitionType=\"None\" PageTransitionDirection=\"NotApplicable\" PageTransitionDuration=\"Medium\">\n"
                + "\t\t<FlattenerPreference LineArtAndTextResolution=\"300\" GradientAndMeshResolution=\"150\" ClipComplexRegions=\"false\" ConvertAllStrokesToOutlines=\"false\" ConvertAllTextToOutlines=\"false\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<RasterVectorBalance type=\"double\">50</RasterVectorBalance>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t</FlattenerPreference>\n"
                + "\t\t<Page Self=\"" + pageId + "\" AppliedAlternateLayout=\"ub5\" LayoutRule=\"UseMaster\" SnapshotBlendingMode=\"IgnoreLayoutSnapshots\" OptionalPage=\"false\" GeometricBounds=\"0 0 " + PAGE_HEIGHT + " " + PAGE_WIDTH + "\" ItemTransform=\"1 0 0 1 " + PAGE_TX + " " + PAGE_TY + "\" Name=\"" + pageName + "\" AppliedTrapPreset=\"TrapPreset/$ID/kDefaultTrapStyleName\" OverrideList=\"\" AppliedMaster=\"" + MASTER + "\" MasterPageTransform=\"1 0 0 1 0 0\" TabOrder=\"\" GridStartingPoint=\"TopOutside\" UseMasterGrid=\"true\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<Descriptor type=\"list\">\n"
                + "\t\t\t\t\t<ListItem type=\"string\"></ListItem>\n"
                + "\t\t\t\t\t<ListItem type=\"enumeration\">Arabic</ListItem>\n"
                + "\t\t\t\t\t<ListItem type=\"boolean\">true</ListItem>\n"
                + "\t\t\t\t\t<ListItem type=\"boolean\">false</ListItem>\n"
                + "\t\t\t\t\t" + longItems + "\n"
                + "\t\t\t\t\t<ListItem type=\"string\"></ListItem>\n"
                + "\t\t\t\t</Descriptor>\n"
                + "\t\t\t\t<PageColor type=\"enumeration\">UseMasterColor</PageColor>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t\t<MarginPreference ColumnCount=\"1\" ColumnGutter=\"12\" Top=\"" + MARGIN + "\" Bottom=\"" + MARGIN + "\" Left=\"" + MARGIN + "\" Right=\"" + MARGIN + "\" ColumnDirection=\"Horizontal\" ColumnsPositions=\"0 " + (PAGE_WIDTH - 2 * MARGIN) + "\" />\n"
                + "\t\t\t<GridDataInformation FontStyle=\"Regular\" PointSize=\"12\" CharacterAki=\"0\" LineAki=\"9\" HorizontalScale=\"100\" VerticalScale=\"100\" LineAlignment=\"LeftOrTopLineJustify\" GridAlignment=\"AlignEmCenter\" CharacterAlignment=\"AlignEmCenter\">\n"
                + "\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t<AppliedFont type=\"string\">Minion Pro</AppliedFont>\n"
                + "\t\t\t\t</Properties>\n"
                + "\t\t\t</GridDataInformation>\n"
                + "\t\t</Page>\n"
                + framesXml
                + "\t</Spread>\n"
                + "</idPkg:Spread>\n";
    }

    private static String roughWorkStoryXml(String storyId) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Story xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Story Self=\"" + storyId + "\" AppliedTOCStyle=\"n\" UserText=\"true\" IsEndnoteStory=\"false\" TrackChanges=\"false\" StoryTitle=\"$ID/\" AppliedNamedGrid=\"n\">\n"
                + "\t\t<StoryPreference OpticalMarginAlignment=\"false\" OpticalMarginSize=\"12\" FrameType=\"TextFrameType\" StoryOrientation=\"Horizontal\" StoryDirection=\"LeftToRightDirection\" />\n"
                + "\t\t<InCopyExportOption IncludeGraphicProxies=\"true\" IncludeAllResources=\"false\" />\n"
                + "\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\" Justification=\"CenterAlign\">\n"
                + "\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" FontStyle=\"Bold\" PointSize=\"14\">\n"
                + "\t\t\t\t<Content>FOR ROUGH WORK ONLY</Content>\n"
                + "\t\t\t\t<Br />\n"
                + "\t\t\t</CharacterStyleRange>\n"
                + "\t\t</ParagraphStyleRange>\n"
                + "\t</Story>\n"
                + "</idPkg:Story>\n";
    }

    // === plumbing ===

    /** Text made safe inside an XML element: &, < and > escaped, and control characters XML 1.0
     * does not allow (e.g. a stray form feed from OCR) dropped — any of them makes InDesign reject
     * the whole file as "not well-formed". */
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static byte[] readClasspathBytes(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return in.readAllBytes();
        }
    }

    /** Builds the IDML zip in memory — mimetype must be the first entry, stored uncompressed. */
    private static byte[] writeIdmlZip(TreeMap<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            byte[] mimetype = files.remove("mimetype");
            ZipEntry mimeEntry = new ZipEntry("mimetype");
            mimeEntry.setMethod(ZipEntry.STORED);
            mimeEntry.setSize(mimetype.length);
            CRC32 crc = new CRC32();
            crc.update(mimetype);
            mimeEntry.setCrc(crc.getValue());
            zos.putNextEntry(mimeEntry);
            zos.write(mimetype);
            zos.closeEntry();

            for (var entry : files.entrySet()) {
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
