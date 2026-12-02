package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.infrastructure.config.ExcelExportProperties;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Picture;
import org.apache.poi.ss.usermodel.RichTextString;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Renders extracted questions to a formatted, equation-aware .xlsx — excel-generator.md. Input is
 * the same {@code QuestionRow[]} contract used by the extraction stage (question-extractor.md §9),
 * so this is equally usable for a fresh extraction or a row set reloaded from the database (§7).
 */
@Service
public class QuestionExcelExportService {

    private static final Logger log = LoggerFactory.getLogger(QuestionExcelExportService.class);

    private static final int MIN_OPTION_COLUMNS = 4;
    private static final double COL_WIDTH_QNO = 8.5;
    private static final double COL_WIDTH_LANGUAGE = 12.5;
    private static final double COL_WIDTH_QUESTION = 60;
    private static final double COL_WIDTH_OPTION = 30;
    private static final double PIXELS_PER_CHAR = 7.0; // approximation for default Calibri 11 — POI has no exact inverse
    private static final int CELL_HORIZONTAL_PADDING_PX = 4;
    private static final double ROW_HEIGHT_MARGIN_PT = 4;

    private final ExcelExportProperties properties;
    private final EquationImageRenderer equationImageRenderer;

    public QuestionExcelExportService(ExcelExportProperties properties, EquationImageRenderer equationImageRenderer) {
        this.properties = properties;
        this.equationImageRenderer = equationImageRenderer;
    }

    /**
     * {@code groups} are the passage / shared-figure groups the rows' {@code groupRef} point at:
     * a PASSAGE gets its own row just before its first question, a FIGURE a row just after it,
     * and a trailing "Group" column marks every row belonging to a group.
     */
    public byte[] export(List<QuestionRow> inputRows, List<QuestionGroupRow> inputGroups, String baseName) {
        List<QuestionRow> rows = inputRows == null ? List.of() : inputRows;
        Map<String, QuestionGroupRow> groups = new LinkedHashMap<>();
        for (QuestionGroupRow group : inputGroups == null ? List.<QuestionGroupRow>of() : inputGroups) {
            groups.putIfAbsent(groupKey(group.groupRef(), group.language()), group);
        }
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet(sanitizeSheetName(baseName));

            int maxOptions = Math.max(MIN_OPTION_COLUMNS,
                    rows.stream().mapToInt(r -> r.options() == null ? 0 : r.options().size()).max().orElse(MIN_OPTION_COLUMNS));
            boolean bilingual = isBilingual(rows);
            int blockCols = 3 + maxOptions;
            int groupCol = bilingual ? blockCols * 2 : blockCols;
            int totalCols = groupCol + 1;

            CellStyle headerStyle = headerStyle(workbook);
            CellStyle bodyStyle = bodyStyle(workbook);

            writeHeaderRow(sheet, headerStyle, maxOptions, bilingual);
            writeCell(sheet.getRow(0), groupCol, "Group", headerStyle);
            int lastDataRow = bilingual
                    ? writeBilingualRows(sheet, bodyStyle, rows, groups, maxOptions, groupCol)
                    : writeSingleLanguageRows(sheet, bodyStyle, rows, groups, maxOptions, groupCol);

            applyColumnWidths(sheet, maxOptions, bilingual);
            sheet.setColumnWidth(groupCol, charsToWidthUnits(COL_WIDTH_QNO));
            sheet.createFreezePane(0, 1);
            if (lastDataRow >= 1 && totalCols > 0) {
                sheet.setAutoFilter(new CellRangeAddress(0, lastDataRow, 0, totalCols - 1));
            }

            if (properties.renderEquations()) {
                renderEquationImages(workbook, sheet, blockCols, bilingual ? 2 : 1, lastDataRow, maxOptions);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate Excel export", e);
        }
    }

    // ---------------------------------------------------------------- layout

    private boolean isBilingual(List<QuestionRow> rows) {
        boolean hasEnglish = rows.stream().anyMatch(r -> "ENGLISH".equalsIgnoreCase(r.language()));
        boolean hasHindi = rows.stream().anyMatch(r -> "HINDI".equalsIgnoreCase(r.language()));
        return hasEnglish && hasHindi;
    }

    private int writeSingleLanguageRows(Sheet sheet, CellStyle bodyStyle, List<QuestionRow> rows,
                                        Map<String, QuestionGroupRow> groups, int maxOptions, int groupCol) {
        int rowIndex = 1;
        String currentRef = null;
        for (QuestionRow row : rows) {
            String ref = row.groupRef();
            boolean firstOfGroup = ref != null && !ref.equals(currentRef);
            currentRef = ref;
            QuestionGroupRow group = ref == null ? null : findGroup(groups, ref, row.language());
            if (firstOfGroup && group != null && isPassage(group)) {
                writeGroupRow(sheet.createRow(rowIndex++), 0, group, maxOptions, bodyStyle);
                writeCell(sheet.getRow(rowIndex - 1), groupCol, ref, bodyStyle);
            }
            Row sheetRow = sheet.createRow(rowIndex++);
            writeBlock(sheetRow, 0, row, maxOptions, bodyStyle);
            writeCell(sheetRow, groupCol, ref == null ? "" : ref, bodyStyle);
            if (firstOfGroup && group != null && !isPassage(group)) {
                writeGroupRow(sheet.createRow(rowIndex++), 0, group, maxOptions, bodyStyle);
                writeCell(sheet.getRow(rowIndex - 1), groupCol, ref, bodyStyle);
            }
        }
        return rowIndex - 1;
    }

    /**
     * Mixed-layout bilingual papers (extracted with PAIRED/SINGLE and print-column information):
     * rows come from {@link TwoColumnRows} — translated pairs side by side, single-language sections
     * laid out as printed (left-column question beside right-column question, each with its own
     * number). A group's passage row goes just before its first question, on that question's side
     * (both sides for a bilingual passage); a shared figure's row just after it.
     */
    private int writeTwoColumnRows(Sheet sheet, CellStyle bodyStyle, List<QuestionRow> rows,
                                   Map<String, QuestionGroupRow> groups, int maxOptions, int groupCol) {
        int blockCols = 3 + maxOptions;
        int rowIndex = 1;
        // A group's passage goes before its FIRST question in paper order — not whichever of its
        // questions the side-by-side rows reach first (Q41 in the left column can share a row
        // with nothing, while Q42 in the right column sits a row higher beside Q40).
        Map<String, QuestionRow> firstOfGroup = new LinkedHashMap<>();
        for (QuestionRow q : rows) {
            if (q.groupRef() != null) {
                firstOfGroup.putIfAbsent(q.groupRef() + "|" + q.language(), q);
            }
        }
        for (TwoColumnRows.Row pair : TwoColumnRows.build(rows)) {
            QuestionGroupRow[] before = new QuestionGroupRow[2];
            QuestionGroupRow[] after = new QuestionGroupRow[2];
            QuestionRow[] sides = {pair.left(), pair.right()};
            for (int side = 0; side < 2; side++) {
                QuestionRow q = sides[side];
                if (q == null || q.groupRef() == null || firstOfGroup.get(q.groupRef() + "|" + q.language()) != q) {
                    continue;
                }
                QuestionGroupRow group = findGroup(groups, q.groupRef(), q.language());
                if (group != null) {
                    (isPassage(group) ? before : after)[side] = group;
                }
            }
            rowIndex = writeSideGroupRow(sheet, rowIndex, before, maxOptions, blockCols, groupCol, bodyStyle);
            Row sheetRow = sheet.createRow(rowIndex++);
            writeBlock(sheetRow, 0, pair.left(), maxOptions, bodyStyle);
            writeBlock(sheetRow, blockCols, pair.right(), maxOptions, bodyStyle);
            String ref = pair.left() != null && pair.left().groupRef() != null ? pair.left().groupRef()
                    : pair.right() != null ? pair.right().groupRef() : null;
            writeCell(sheetRow, groupCol, ref == null ? "" : ref, bodyStyle);
            rowIndex = writeSideGroupRow(sheet, rowIndex, after, maxOptions, blockCols, groupCol, bodyStyle);
        }
        return rowIndex - 1;
    }

    private int writeSideGroupRow(Sheet sheet, int rowIndex, QuestionGroupRow[] sides, int maxOptions, int blockCols,
                                  int groupCol, CellStyle style) {
        if (sides[0] == null && sides[1] == null) {
            return rowIndex;
        }
        Row row = sheet.createRow(rowIndex);
        if (sides[0] != null) {
            writeGroupRow(row, 0, sides[0], maxOptions, style);
        }
        if (sides[1] != null) {
            writeGroupRow(row, blockCols, sides[1], maxOptions, style);
        }
        writeCell(row, groupCol, (sides[0] != null ? sides[0] : sides[1]).groupRef(), style);
        return rowIndex + 1;
    }

    private int writeBilingualRows(Sheet sheet, CellStyle bodyStyle, List<QuestionRow> rows,
                                   Map<String, QuestionGroupRow> groups, int maxOptions, int groupCol) {
        if (TwoColumnRows.hasLayout(rows)) {
            return writeTwoColumnRows(sheet, bodyStyle, rows, groups, maxOptions, groupCol);
        }
        Map<String, QuestionRow> english = new LinkedHashMap<>();
        Map<String, QuestionRow> hindi = new LinkedHashMap<>();
        Set<String> orderedKeys = new LinkedHashSet<>();

        for (QuestionRow row : rows) {
            String key = pairKey(row.questionNumber());
            if ("ENGLISH".equalsIgnoreCase(row.language())) {
                english.putIfAbsent(key, row);
            } else if ("HINDI".equalsIgnoreCase(row.language())) {
                hindi.putIfAbsent(key, row);
            }
            orderedKeys.add(key);
        }

        int blockCols = 3 + maxOptions;
        int rowIndex = 1;
        String currentRef = null;
        for (String key : orderedKeys) {
            QuestionRow en = english.get(key);
            QuestionRow hi = hindi.get(key);
            String ref = en != null && en.groupRef() != null ? en.groupRef() : hi != null ? hi.groupRef() : null;
            boolean firstOfGroup = ref != null && !ref.equals(currentRef);
            currentRef = ref;
            QuestionGroupRow enGroup = ref == null ? null : groups.get(groupKey(ref, "ENGLISH"));
            QuestionGroupRow hiGroup = ref == null ? null : groups.get(groupKey(ref, "HINDI"));
            QuestionGroupRow anyGroup = enGroup != null ? enGroup : hiGroup;

            if (firstOfGroup && anyGroup != null && isPassage(anyGroup)) {
                rowIndex = writeBilingualGroupRow(sheet, rowIndex, enGroup, hiGroup, ref, maxOptions, blockCols, groupCol, bodyStyle);
            }
            Row sheetRow = sheet.createRow(rowIndex++);
            writeBlock(sheetRow, 0, en, maxOptions, bodyStyle);
            writeBlock(sheetRow, blockCols, hi, maxOptions, bodyStyle);
            writeCell(sheetRow, groupCol, ref == null ? "" : ref, bodyStyle);
            if (firstOfGroup && anyGroup != null && !isPassage(anyGroup)) {
                rowIndex = writeBilingualGroupRow(sheet, rowIndex, enGroup, hiGroup, ref, maxOptions, blockCols, groupCol, bodyStyle);
            }
        }
        return rowIndex - 1;
    }

    private int writeBilingualGroupRow(Sheet sheet, int rowIndex, QuestionGroupRow enGroup, QuestionGroupRow hiGroup,
                                       String ref, int maxOptions, int blockCols, int groupCol, CellStyle style) {
        Row row = sheet.createRow(rowIndex);
        if (enGroup != null) {
            writeGroupRow(row, 0, enGroup, maxOptions, style);
        }
        if (hiGroup != null) {
            writeGroupRow(row, blockCols, hiGroup, maxOptions, style);
        }
        writeCell(row, groupCol, ref, style);
        return rowIndex + 1;
    }

    /** A passage (heading + text, line breaks kept) or a shared-figure marker, in the Question column. */
    private void writeGroupRow(Row row, int startCol, QuestionGroupRow group, int maxOptions, CellStyle style) {
        String heading = group.heading() == null ? "" : group.heading();
        String body = isPassage(group)
                ? nullToEmpty(group.text())
                : "[Shared figure" + (group.pageNumber() == null ? "" : " — manuscript page " + group.pageNumber()) + "]";
        int col = startCol;
        writeCell(row, col++, group.groupRef() + ("SECTION".equals(group.kind()) ? " Section"
                : isPassage(group) ? " Passage" : " Figure"), style);
        writeCell(row, col++, nullToEmpty(group.language()), style);
        writeCell(row, col++, heading.isEmpty() ? body : heading + "\n" + body, style);
        for (int i = 0; i < maxOptions; i++) {
            writeCell(row, col++, "", style);
        }
    }

    /** This language's copy of the group, else any copy (a monolingual paper's group may have no language). */
    private static QuestionGroupRow findGroup(Map<String, QuestionGroupRow> groups, String ref, String language) {
        QuestionGroupRow exact = groups.get(groupKey(ref, language));
        if (exact != null) {
            return exact;
        }
        return groups.values().stream().filter(g -> ref.equals(g.groupRef())).findFirst().orElse(null);
    }

    private static boolean isPassage(QuestionGroupRow group) {
        return "PASSAGE".equals(group.kind()) || "SECTION".equals(group.kind()); // both go before their questions
    }

    private static String groupKey(String ref, String language) {
        return ref + "|" + (language == null ? "" : language.toUpperCase());
    }

    /** Writes one Q.No/Language/Question/Options block starting at {@code startCol}; blank cells if {@code data} is null. */
    private void writeBlock(Row row, int startCol, QuestionRow data, int maxOptions, CellStyle style) {
        int col = startCol;
        writeCell(row, col++, data == null ? "" : formatQuestionNumberForDisplay(data.questionNumber()), style);
        writeCell(row, col++, data == null ? "" : nullToEmpty(data.language()), style);
        writeCell(row, col++, data == null ? "" : nullToEmpty(data.question()), style);
        List<String> options = data == null || data.options() == null ? List.of() : data.options();
        for (int i = 0; i < maxOptions; i++) {
            writeCell(row, col++, i < options.size() ? nullToEmpty(options.get(i)) : "", style);
        }
    }

    /** "1"/"01"/" 1 " all normalize to the same pairing key "1"; non-numeric labels fall back to their trimmed literal. */
    private String pairKey(String questionNumber) {
        if (questionNumber == null) {
            return "";
        }
        String digits = questionNumber.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return questionNumber.trim();
        }
        try {
            return String.valueOf(Integer.parseInt(digits));
        } catch (NumberFormatException e) {
            return digits;
        }
    }

    /** Display-only: zero-pad purely numeric question numbers to 2 digits; never touches the pairing key. */
    private String formatQuestionNumberForDisplay(String questionNumber) {
        if (questionNumber == null) {
            return "";
        }
        String trimmed = questionNumber.trim();
        if (trimmed.matches("\\d+")) {
            return String.format("%02d", Integer.parseInt(trimmed));
        }
        return questionNumber;
    }

    private String sanitizeSheetName(String baseName) {
        String sanitized = baseName == null ? "" : baseName.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        if (sanitized.length() > 31) {
            sanitized = sanitized.substring(0, 31).trim();
        }
        return sanitized.isEmpty() ? "Questions" : sanitized;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    // ---------------------------------------------------------------- header/style

    private void writeHeaderRow(Sheet sheet, CellStyle headerStyle, int maxOptions, boolean bilingual) {
        Row header = sheet.createRow(0);
        int blockCols = 3 + maxOptions;
        int blocks = bilingual ? 2 : 1;
        for (int b = 0; b < blocks; b++) {
            int col = b * blockCols;
            writeCell(header, col++, "Q. No.", headerStyle);
            writeCell(header, col++, "Language", headerStyle);
            writeCell(header, col++, "Question", headerStyle);
            for (int i = 1; i <= maxOptions; i++) {
                writeCell(header, col++, "Option " + i, headerStyle);
            }
        }
    }

    private void applyColumnWidths(Sheet sheet, int maxOptions, boolean bilingual) {
        int blockCols = 3 + maxOptions;
        int blocks = bilingual ? 2 : 1;
        for (int b = 0; b < blocks; b++) {
            int base = b * blockCols;
            sheet.setColumnWidth(base, charsToWidthUnits(COL_WIDTH_QNO));
            sheet.setColumnWidth(base + 1, charsToWidthUnits(COL_WIDTH_LANGUAGE));
            sheet.setColumnWidth(base + 2, charsToWidthUnits(COL_WIDTH_QUESTION));
            for (int i = 0; i < maxOptions; i++) {
                sheet.setColumnWidth(base + 3 + i, charsToWidthUnits(COL_WIDTH_OPTION));
            }
        }
    }

    private int charsToWidthUnits(double chars) {
        return (int) Math.round(chars * 256);
    }

    private CellStyle headerStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorders(style);
        return style;
    }

    private CellStyle bodyStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setWrapText(true);
        style.setVerticalAlignment(VerticalAlignment.TOP);
        applyThinBorders(style);
        return style;
    }

    private void applyThinBorders(CellStyle style) {
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
    }

    private void writeCell(Row row, int col, String value, CellStyle style) {
        Cell cell = row.createCell(col);
        UnderlineMarkup.writeCell(cell, value, row.getSheet().getWorkbook()); // <u>…</u> -> real underline
        cell.setCellStyle(style);
    }

    // ---------------------------------------------------------------- equation images (§3)

    private void renderEquationImages(Workbook workbook, Sheet sheet, int blockCols, int blocks, int lastDataRow, int maxOptions) {
        if (lastDataRow < 1) {
            return;
        }
        Drawing<?> drawing = sheet.createDrawingPatriarch();
        CreationHelper factory = workbook.getCreationHelper();
        Font superscriptFont = scriptFont(workbook, Font.SS_SUPER);
        Font subscriptFont = scriptFont(workbook, Font.SS_SUB);

        for (int rowIndex = 1; rowIndex <= lastDataRow; rowIndex++) {
            Row row = sheet.getRow(rowIndex);
            if (row == null) {
                continue;
            }
            for (int block = 0; block < blocks; block++) {
                int base = block * blockCols;
                // Only the "Question" and "Option N" positions can contain math; Q.No/Language never do.
                processCellForEquations(workbook, sheet, drawing, factory, row, base + 2, COL_WIDTH_QUESTION,
                        superscriptFont, subscriptFont);
                for (int i = 0; i < maxOptions; i++) {
                    processCellForEquations(workbook, sheet, drawing, factory, row, base + 3 + i, COL_WIDTH_OPTION,
                            superscriptFont, subscriptFont);
                }
            }
        }
    }

    private Font scriptFont(Workbook workbook, short typeOffset) {
        Font font = workbook.createFont();
        font.setTypeOffset(typeOffset);
        return font;
    }

    private void processCellForEquations(Workbook workbook, Sheet sheet, Drawing<?> drawing, CreationHelper factory,
                                          Row row, int colIndex, double columnCharWidth,
                                          Font superscriptFont, Font subscriptFont) {
        Cell cell = row.getCell(colIndex);
        if (cell == null || cell.getCellType() != CellType.STRING) {
            return;
        }
        String raw = cell.getStringCellValue();
        if (raw == null || raw.isEmpty()) {
            return;
        }

        List<LatexSegment> segments = LatexSegmentParser.parse(raw);
        if (!LatexSegmentParser.hasMathSegment(segments)) {
            return;
        }

        // Prefer real, styled text over an image wherever every math segment is simple enough
        // (a base plus exponents/subscripts and/or basic symbols) — it's crisp at any zoom,
        // searchable/copyable, and — unlike the image path — doesn't care whether the
        // surrounding prose is non-Latin, since it's not being rasterized into a single picture.
        RichTextString richText = tryBuildRichText(factory, segments, superscriptFont, subscriptFont);
        if (richText != null) {
            cell.setCellValue(richText);
            return;
        }

        boolean scriptOk = equationImageRenderer.isScriptSupported(segments);
        boolean lengthOk = equationImageRenderer.surroundingTextLength(segments) <= properties.equationMaxSurroundingChars();

        if (scriptOk && lengthOk) {
            try {
                String combinedLatex = equationImageRenderer.combinedLatex(segments);
                BufferedImage image = equationImageRenderer.renderPng(combinedLatex);
                embedImage(workbook, sheet, drawing, factory, cell, image, columnCharWidth, raw);
                return;
            } catch (InvalidLatexException e) {
                log.warn("Cell at row {} col {} had unparseable LaTeX, falling back to plain text: {}",
                        cell.getRowIndex(), cell.getColumnIndex(), e.getMessage());
            }
        }

        cell.setCellValue(LatexSegmentParser.stripDelimiters(segments));
    }

    /** Null return means at least one math segment needs real 2D layout (frac/sqrt/etc.) — caller falls back to the image path. */
    private RichTextString tryBuildRichText(CreationHelper factory, List<LatexSegment> segments,
                                             Font superscriptFont, Font subscriptFont) {
        List<SimpleMathText.Run> allRuns = new ArrayList<>();
        for (LatexSegment segment : segments) {
            if (!segment.isMath()) {
                allRuns.add(new SimpleMathText.Run(segment.text(), SimpleMathText.ScriptType.NORMAL));
                continue;
            }
            Optional<List<SimpleMathText.Run>> converted = SimpleMathText.tryConvert(segment.text());
            if (converted.isEmpty()) {
                return null;
            }
            allRuns.addAll(converted.get());
        }

        StringBuilder combined = new StringBuilder();
        for (SimpleMathText.Run run : allRuns) {
            combined.append(run.text());
        }

        RichTextString richText = factory.createRichTextString(combined.toString());
        int pos = 0;
        for (SimpleMathText.Run run : allRuns) {
            int end = pos + run.text().length();
            switch (run.scriptType()) {
                case SUPERSCRIPT -> richText.applyFont(pos, end, superscriptFont);
                case SUBSCRIPT -> richText.applyFont(pos, end, subscriptFont);
                case NORMAL -> { /* default font, nothing to apply */ }
            }
            pos = end;
        }
        return richText;
    }

    private void embedImage(Workbook workbook, Sheet sheet, Drawing<?> drawing, CreationHelper factory, Cell cell,
                             BufferedImage image, double columnCharWidth, String originalRawValue) {
        byte[] pngBytes = toPngBytes(image);
        int pictureIndex = workbook.addPicture(pngBytes, Workbook.PICTURE_TYPE_PNG);

        double availableWidthPx = Math.max(1, columnCharWidth * PIXELS_PER_CHAR - 2 * CELL_HORIZONTAL_PADDING_PX);
        // The image was rendered at EquationImageRenderer.SUPERSAMPLE_FACTOR× the intended
        // on-screen size, so displaying it at its native pixel size (scale=1.0) would make it 4x
        // too big — the baseline scale brings it back to the originally-intended display size,
        // downsampling from the higher-detail source for crisper edges. If even that's too wide
        // for the column, shrink further to fit, same as before.
        double baseScale = 1.0 / EquationImageRenderer.SUPERSAMPLE_FACTOR;
        double widthAtBaseScale = image.getWidth() * baseScale;
        double scale = widthAtBaseScale > availableWidthPx ? availableWidthPx / image.getWidth() : baseScale;

        int rowIndex = cell.getRowIndex();
        int colIndex = cell.getColumnIndex();
        int offsetEmu = Units.pixelToEMU(CELL_HORIZONTAL_PADDING_PX);

        ClientAnchor anchor = drawing.createAnchor(offsetEmu, offsetEmu, 0, 0, colIndex, rowIndex, colIndex + 1, rowIndex + 1);
        anchor.setAnchorType(ClientAnchor.AnchorType.MOVE_DONT_RESIZE);

        Picture picture = drawing.createPicture(anchor, pictureIndex);
        picture.resize(scale);

        // Cell text is fully represented by the image now; preserve the original raw (still
        // $-delimited) text as a hidden comment so downstream consumers can round-trip it — §3.6.
        cell.setBlank();
        Comment comment = drawing.createCellComment(newCommentAnchor(factory, colIndex, rowIndex));
        comment.setString(factory.createRichTextString(originalRawValue));
        comment.setVisible(false);
        cell.setCellComment(comment);

        double scaledHeightPx = image.getHeight() * scale;
        double scaledHeightPt = scaledHeightPx * 0.75 + ROW_HEIGHT_MARGIN_PT;
        Row row = cell.getRow();
        if (scaledHeightPt > row.getHeightInPoints()) {
            row.setHeightInPoints((float) scaledHeightPt);
        }
    }

    private ClientAnchor newCommentAnchor(CreationHelper factory, int colIndex, int rowIndex) {
        ClientAnchor anchor = factory.createClientAnchor();
        anchor.setCol1(colIndex);
        anchor.setRow1(rowIndex);
        anchor.setCol2(colIndex + 2);
        anchor.setRow2(rowIndex + 2);
        return anchor;
    }

    private byte[] toPngBytes(BufferedImage image) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode equation image", e);
        }
    }
}
