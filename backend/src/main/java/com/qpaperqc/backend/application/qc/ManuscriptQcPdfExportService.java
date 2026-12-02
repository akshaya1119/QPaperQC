package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.extraction.UnderlineMarkup;
import com.qpaperqc.backend.application.ManuscriptQcService;
import com.qpaperqc.backend.application.pdf.ScriptAwarePdfText;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRunRule;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The Error Processing screen's "Download PDF" — the same run results as the Excel download, as a
 * landscape A4 report with full gridlines. A summary at the top names every rule that was run, its
 * outcome, how many errors it found and how long it took, plus the run's total processing time,
 * followed by the error table itself (header row repeated on every page).
 */
@Service
public class ManuscriptQcPdfExportService {

    /** Times are shown in IST — the server runs in UTC, but every user of this deployment is in India. */
    private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm:ss a 'IST'");

    private static final float MARGIN = 30f;
    private static final float TITLE_FONT_SIZE = 14f;
    private static final float SECTION_FONT_SIZE = 10.5f;
    private static final float BODY_FONT_SIZE = 8f;
    private static final float CELL_PADDING = 3f;
    private static final float LINE_HEIGHT = BODY_FONT_SIZE + 3.5f;
    private static final Color HEADER_FILL = new Color(0xE6, 0xE6, 0xE6);

    /** Who/what the report is about — resolved by the caller, which has the master repositories. */
    public record ReportHeader(String manuscriptName, String transactionId, String code,
                               String programName, String subjectName) {
    }

    private record Column<T>(String label, float weight, Function<T, String> value) {
    }

    private static final List<Column<RuleSummaryRow>> RULE_COLUMNS = List.of(
            new Column<>("#", 18f, r -> String.valueOf(r.index())),
            new Column<>("Rule", 230f, RuleSummaryRow::ruleName),
            new Column<>("Result", 80f, RuleSummaryRow::result),
            new Column<>("Errors Found", 65f, r -> String.valueOf(r.errorCount())),
            new Column<>("Languages Checked (errors)", 190f, RuleSummaryRow::languagesChecked),
            new Column<>("Time Taken", 75f, RuleSummaryRow::timeTaken));

    private static final List<Column<ErrorRow>> ERROR_COLUMNS = List.of(
            new Column<>("#", 22f, r -> String.valueOf(r.index())),
            new Column<>("Rule", 85f, r -> r.error().getRuleName()),
            new Column<>("Q#", 28f, r -> orEmpty(r.error().getQuestionNumber())),
            new Column<>("Language", 52f, r -> orEmpty(r.error().getLanguage())),
            new Column<>("Severity", 50f, r -> orEmpty(r.error().getSeverity())),
            // The PDF can't underline yet — <u>…</u> markers are removed rather than printed.
            new Column<>("Original Text", 165f, r -> orEmpty(UnderlineMarkup.strip(r.error().getDetectedText()))),
            new Column<>("Suggested Correction", 165f, r -> orEmpty(UnderlineMarkup.strip(r.error().getSuggestedCorrection()))),
            new Column<>("Description", 200f, r -> orEmpty(UnderlineMarkup.strip(r.error().getDescription()))),
            new Column<>("Status", 50f, r -> orEmpty(r.error().getStatus())));

    private record RuleSummaryRow(int index, String ruleName, String result, long errorCount,
                                  String languagesChecked, String timeTaken) {
    }

    private record ErrorRow(int index, ManuscriptQcError error) {
    }

    public byte[] export(ReportHeader header, ManuscriptQcRun run, List<ManuscriptQcRunRule> runRules,
                         List<ManuscriptQcError> errors) {
        PDRectangle pageSize = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()); // landscape

        try (PDDocument document = new PDDocument()) {
            ScriptAwarePdfText.Fonts fonts = ScriptAwarePdfText.Fonts.load(document);
            PageState page = new PageState(document, pageSize, fonts);
            page.start();

            page.text("Error Processing Report — " + header.manuscriptName(), TITLE_FONT_SIZE);
            page.y -= 6f;
            page.text("Transaction ID: " + header.transactionId() + "  |  Code: " + orDash(header.code())
                    + "  |  Program: " + orDash(header.programName()) + "  |  Subject: " + orDash(header.subjectName()),
                    BODY_FONT_SIZE + 1);
            page.text("Run by: " + run.getExecutedBy() + "  |  Started: " + formatTimestamp(run.getExecutedAt())
                    + "  |  Completed: " + formatTimestamp(run.getCompletedAt()), BODY_FONT_SIZE + 1);
            page.text("Total processing time: " + totalTime(run, runRules) + "  |  Rules processed: " + runRules.size()
                    + "  |  Errors found: " + errors.size(), BODY_FONT_SIZE + 1);
            page.y -= 8f;

            page.text("Rules Processed", SECTION_FONT_SIZE);
            page.y -= 2f;
            Map<String, Long> errorsPerRule = errors.stream()
                    .collect(Collectors.groupingBy(ManuscriptQcError::getRuleName, Collectors.counting()));
            List<RuleSummaryRow> ruleRows = new ArrayList<>();
            for (ManuscriptQcRunRule rule : runRules) {
                ruleRows.add(new RuleSummaryRow(ruleRows.size() + 1, rule.getRuleName(), resultLabel(rule.getVerdict()),
                        errorsPerRule.getOrDefault(rule.getRuleName(), 0L), languagesChecked(rule, errors),
                        formatDuration(rule.getDurationMs())));
            }
            // The rule summary is a compact table — sized to its own content rather than stretched
            // across the full page width.
            drawTable(page, RULE_COLUMNS, ruleRows, 0.75f);
            page.y -= 14f;

            page.ensureSpace(SECTION_FONT_SIZE + 40f);
            page.text("Errors", SECTION_FONT_SIZE);
            page.y -= 2f;
            if (errors.isEmpty()) {
                page.text("No errors were found in this run.", BODY_FONT_SIZE + 1);
            } else {
                List<ErrorRow> errorRows = new ArrayList<>();
                for (ManuscriptQcError error : errors) {
                    errorRows.add(new ErrorRow(errorRows.size() + 1, error));
                }
                drawTable(page, ERROR_COLUMNS, errorRows, 1f);
            }
            page.end();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Draws a fully gridded table (every cell boxed), starting a new page — and repeating the
     * shaded header row — whenever the next row won't fit. {@code widthFraction} is the share of
     * the usable page width the table spans. */
    private <T> void drawTable(PageState page, List<Column<T>> columns, List<T> rows, float widthFraction)
            throws IOException {
        float tableWidth = page.usableWidth() * widthFraction;
        float totalWeight = columns.stream().map(Column::weight).reduce(0f, Float::sum);
        List<Float> widths = columns.stream().map(c -> c.weight() / totalWeight * tableWidth).toList();

        List<List<String>> headerCells = wrapRow(page.fonts, columns.stream().map(Column::label).toList(), widths);
        float headerHeight = rowHeight(headerCells);
        page.ensureSpace(headerHeight + LINE_HEIGHT + 2 * CELL_PADDING);
        drawRow(page, headerCells, widths, headerHeight, true);

        for (T row : rows) {
            List<List<String>> cells = wrapRow(page.fonts, columns.stream().map(c -> c.value().apply(row)).toList(), widths);
            float height = rowHeight(cells);
            if (page.y - height < MARGIN) {
                page.end();
                page.start();
                drawRow(page, headerCells, widths, headerHeight, true);
            }
            // A single row taller than a whole page can't be split — it is drawn as-is and simply
            // runs past the bottom margin rather than looping forever on page breaks.
            drawRow(page, cells, widths, height, false);
        }
    }

    private List<List<String>> wrapRow(ScriptAwarePdfText.Fonts fonts, List<String> values, List<Float> widths) {
        List<List<String>> cells = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            cells.add(ScriptAwarePdfText.wrapText(fonts, values.get(i), BODY_FONT_SIZE, widths.get(i) - 2 * CELL_PADDING));
        }
        return cells;
    }

    private float rowHeight(List<List<String>> cells) {
        int maxLines = cells.stream().mapToInt(List::size).max().orElse(1);
        return maxLines * LINE_HEIGHT + 2 * CELL_PADDING;
    }

    private void drawRow(PageState page, List<List<String>> cells, List<Float> widths, float height, boolean header)
            throws IOException {
        PDPageContentStream stream = page.stream;
        float x = MARGIN;
        float top = page.y;
        float bottom = top - height;

        if (header) {
            stream.setNonStrokingColor(HEADER_FILL);
            stream.addRect(MARGIN, bottom, widths.stream().reduce(0f, Float::sum), height);
            stream.fill();
            stream.setNonStrokingColor(Color.BLACK);
        }

        stream.setLineWidth(0.5f);
        for (int i = 0; i < cells.size(); i++) {
            float width = widths.get(i);
            float textY = top - CELL_PADDING - BODY_FONT_SIZE + 1;
            for (String line : cells.get(i)) {
                ScriptAwarePdfText.drawLine(stream, page.fonts, line, x + CELL_PADDING, textY, BODY_FONT_SIZE);
                textY -= LINE_HEIGHT;
            }
            stream.addRect(x, bottom, width, height);
            x += width;
        }
        stream.stroke();
        page.y = bottom;
    }

    /** "English (35), Hindi (0)" — a language listed with 0 was checked and came back clean, which
     * is what distinguishes it from a language the rule never examined (absent from the list). */
    private static String languagesChecked(ManuscriptQcRunRule rule, List<ManuscriptQcError> errors) {
        if (rule.getLanguagesChecked() == null) {
            return ManuscriptQcService.VERDICT_NOT_AUTOMATED.equals(rule.getVerdict()) ? "—" : "Not recorded";
        }
        List<String> parts = new ArrayList<>();
        for (String language : rule.getLanguagesChecked().split(",")) {
            long count = errors.stream()
                    .filter(e -> rule.getRuleName().equals(e.getRuleName()) && language.equals(e.getLanguage()))
                    .count();
            parts.add(displayLanguage(language) + " (" + count + ")");
        }
        return String.join(", ", parts);
    }

    private static String displayLanguage(String language) {
        return language.isEmpty() ? language : language.charAt(0) + language.substring(1).toLowerCase();
    }

    private String totalTime(ManuscriptQcRun run, List<ManuscriptQcRunRule> runRules) {
        if (run.getExecutedAt() != null && run.getCompletedAt() != null) {
            return formatDuration(Duration.between(run.getExecutedAt(), run.getCompletedAt()).toMillis());
        }
        if (run.getCompletedAt() == null && runRules.stream().anyMatch(r -> r.getDurationMs() != null)) {
            long sum = runRules.stream().mapToLong(r -> r.getDurationMs() == null ? 0 : r.getDurationMs()).sum();
            return formatDuration(sum) + " (run did not complete)";
        }
        return "Not recorded";
    }

    private static String resultLabel(String verdict) {
        if (verdict == null) {
            return "—";
        }
        return switch (verdict) {
            case ManuscriptQcService.VERDICT_PASS -> "Passed";
            case ManuscriptQcService.VERDICT_FAIL -> "Errors found";
            case ManuscriptQcService.VERDICT_NOT_AUTOMATED -> "Not automated";
            default -> verdict;
        };
    }

    /** "850 ms", "42 s", "3 min 05 s", "1 h 02 min" — or "Not recorded" for runs before timing existed. */
    static String formatDuration(Long millis) {
        if (millis == null) {
            return "Not recorded";
        }
        if (millis < 1000) {
            return millis + " ms";
        }
        long totalSeconds = Math.round(millis / 1000.0);
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return hours + " h " + String.format("%02d", minutes) + " min";
        }
        if (minutes > 0) {
            return minutes + " min " + String.format("%02d", seconds) + " s";
        }
        return seconds + " s";
    }

    private static String formatTimestamp(OffsetDateTime value) {
        return value == null ? "—" : value.atZoneSameInstant(DISPLAY_ZONE).format(TIMESTAMP_FORMAT);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String orDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    /** The in-progress page and its content stream — PDFBox streams must be closed per page. */
    private static final class PageState {
        private final PDDocument document;
        private final PDRectangle pageSize;
        private final ScriptAwarePdfText.Fonts fonts;
        private PDPageContentStream stream;
        private float y;

        PageState(PDDocument document, PDRectangle pageSize, ScriptAwarePdfText.Fonts fonts) {
            this.document = document;
            this.pageSize = pageSize;
            this.fonts = fonts;
        }

        float usableWidth() {
            return pageSize.getWidth() - 2 * MARGIN;
        }

        void start() throws IOException {
            PDPage page = new PDPage(pageSize);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = pageSize.getHeight() - MARGIN;
        }

        void end() throws IOException {
            stream.close();
        }

        void ensureSpace(float needed) throws IOException {
            if (y - needed < MARGIN) {
                end();
                start();
            }
        }

        /** One line of free text (title/summary), wrapped to the page width if it's too long. */
        void text(String value, float fontSize) throws IOException {
            for (String line : ScriptAwarePdfText.wrapText(fonts, value, fontSize, usableWidth())) {
                ensureSpace(fontSize + 4f);
                y -= fontSize;
                ScriptAwarePdfText.drawLine(stream, fonts, line, MARGIN, y, fontSize);
                y -= 4f;
            }
        }
    }
}
