package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Export to IDML formatting: the paper's and each question's own font size and spacing. */
class IdmlFormatTest {

    private final IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
    private final IdmlPackageReader reader = new IdmlPackageReader();

    private static List<IdmlTemplateGenerator.Question> questions(boolean bilingual) {
        List<IdmlTemplateGenerator.Question> qs = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            String n = String.format("%02d", i);
            qs.add(new IdmlTemplateGenerator.Question(n, "Sample stem " + n, List.of("Option A", "Option B", "Option C", "Option D"),
                    bilingual ? "नमूना " + n : null, bilingual ? List.of("क", "ख", "ग", "घ") : null, false));
        }
        return qs;
    }

    private byte[] bilingual(IdmlTemplateGenerator.RowFormat rowFormat, IdmlFormat format) throws IOException {
        return generator.generate(questions(true), IdmlTemplateGenerator.Language.BILINGUAL, rowFormat,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(4), 0, "t", "S.pdf", null, format, null, null);
    }

    private byte[] single(IdmlTemplateGenerator.Columns columns, IdmlFormat format) throws IOException {
        return generator.generate(questions(false), IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                columns, List.of(4), 0, "t", "S.pdf", null, format, Collections.nCopies(4, 120.0), null);
    }

    private static Map<String, String> unzip(byte[] idml) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(idml))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                files.put(e.getName(), new String(z.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return files;
    }

    private static String stories(byte[] idml) throws IOException {
        StringBuilder all = new StringBuilder();
        unzip(idml).forEach((k, v) -> { if (k.startsWith("Stories/")) all.append(v); });
        return all.toString();
    }

    /** The cell (attributes + body) holding {@code text}. */
    private static List<String> cellsContaining(String stories, String text) {
        List<String> found = new ArrayList<>();
        Matcher m = Pattern.compile("<Cell [^>]*>.*?</Cell>", Pattern.DOTALL).matcher(stories);
        while (m.find()) {
            if (m.group().contains(text)) {
                found.add(m.group());
            }
        }
        return found;
    }

    private static String withoutSignature(byte[] idml) throws IOException {
        Map<String, String> files = unzip(idml);
        files.remove("XML/BackingStory.xml"); // carries the generation time
        return files.toString();
    }

    private static IdmlFormat format(Double afterQ, Double afterO, Double between, Map<String, IdmlFormat.QuestionFormat> own) {
        return new IdmlFormat(12, afterQ, afterO, between, own);
    }

    @Test
    void standardSettingsWriteExactlyWhatTheExportAlwaysWrote() throws IOException {
        byte[] old = generator.generate(questions(true), IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.TWO_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(4), 0, "t", "S.pdf", null, 12, null, null);
        assertEquals(withoutSignature(old), withoutSignature(bilingual(IdmlTemplateGenerator.RowFormat.TWO_ROW, IdmlFormat.standard(12))));
        String xml = stories(old);
        assertTrue(xml.contains("SpaceAfter=\"1\"") && xml.contains("SpaceAfter=\"0\""), "today's spacing");
    }

    @Test
    void aQuestionsOwnFontSizeAppliesToThatQuestionOnlyInBothLanguages() throws IOException {
        String xml = stories(bilingual(IdmlTemplateGenerator.RowFormat.ONE_ROW,
                format(null, null, null, Map.of("02", new IdmlFormat.QuestionFormat(10.5, null, null)))));
        for (String cell : cellsContaining(xml, "02.\t")) {
            assertTrue(cell.contains("PointSize=\"10.5\""), cell);
            assertTrue(cell.contains("<Leading type=\"unit\">20</Leading>"), "minimum 20 pt line spacing enforced: " + cell);
        }
        assertEquals(2, cellsContaining(xml, "02.\t").size(), "English and Hindi");
        for (String cell : cellsContaining(xml, "03.\t")) {
            assertTrue(cell.contains("PointSize=\"12\"") && !cell.contains("PointSize=\"10.5\""), cell);
        }
    }

    @Test
    void spacingLandsWhereItShouldInATable() throws IOException {
        String xml = stories(bilingual(IdmlTemplateGenerator.RowFormat.ONE_ROW, format(4.0, 9.0, 2.5,
                Map.of("03", new IdmlFormat.QuestionFormat(null, 0.0, 3.0)))));
        String q1 = cellsContaining(xml, "01.\t").get(0);
        assertTrue(q1.contains("LeftIndent=\"24\" FirstLineIndent=\"-24\" SpaceAfter=\"4\""), "space after question: " + q1);
        assertTrue(q1.contains("SpaceAfter=\"2.5\""), "space between options: " + q1);
        assertTrue(q1.contains("TextBottomInset=\"9\""), "space after options = cell's bottom padding: " + q1);
        String q3 = cellsContaining(xml, "03.\t").get(0);
        assertTrue(q3.contains("FirstLineIndent=\"-24\" SpaceAfter=\"0\"") && q3.contains("TextBottomInset=\"3\""), "Q03's own: " + q3);
    }

    @Test
    void twoRowSpaceAfterQuestionUsesTheRowsPadding() throws IOException {
        String xml = stories(bilingual(IdmlTemplateGenerator.RowFormat.TWO_ROW, format(8.0, null, null, Map.of())));
        String stem = cellsContaining(xml, "01.\t").get(0);
        assertTrue(stem.contains("TextBottomInset=\"4\"") && stem.contains("FirstLineIndent=\"-24\" SpaceAfter=\"0\""),
                "8 pt = 4 below the text cell + 4 above the options cell: " + stem);
        String options = cellsContaining(xml, "(A)\tOption A").get(0);
        assertTrue(options.contains("TextTopInset=\"4\""), options);
    }

    @Test
    void oneColumnBoxesGetRoomBelowWhenMoreThanTheGapIsAsked() throws IOException {
        Map<String, String> files = unzip(single(IdmlTemplateGenerator.Columns.ONE_COLUMN, format(null, 16.0, null, Map.of())));
        String spreads = String.join("", files.entrySet().stream().filter(e -> e.getKey().startsWith("Spreads/")).map(Map.Entry::getValue).toList());
        // 16 pt after the options = the 10 pt gap between boxes + 6 pt inside the box.
        assertTrue(spreads.contains("<ListItem type=\"unit\">0</ListItem>\n\t\t\t\t\t\t<ListItem type=\"unit\">0</ListItem>\n\t\t\t\t\t\t<ListItem type=\"unit\">6</ListItem>"), "bottom inset 6");
    }

    @Test
    void twoColumnTablesTakeTheSettingsToo() throws IOException {
        String xml = stories(single(IdmlTemplateGenerator.Columns.TWO_COLUMN, format(3.0, 7.0, 1.0, Map.of())));
        String q1 = cellsContaining(xml, "01.\t").get(0);
        assertTrue(q1.contains("FirstLineIndent=\"-24\" SpaceAfter=\"3\"") && q1.contains("SpaceAfter=\"1\"") && q1.contains("TextBottomInset=\"7\""), q1);
    }

    @Test
    void theEstimateFollowsTheSettings() {
        var q = questions(true).get(0);
        double standard = IdmlLayoutEstimator.height(q, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, IdmlFormat.standard(12));
        double spaced = IdmlLayoutEstimator.height(q, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, format(5.0, 10.0, 2.0, Map.of()));
        // +4 after the question, +4 after the options, +2 between each of the 4 options (3 gaps).
        assertEquals(standard + 4 + 4 + 6, spaced, 0.001);
        double smaller = IdmlLayoutEstimator.height(q, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, format(null, null, null, Map.of("01", new IdmlFormat.QuestionFormat(9.0, null, null))));
        assertTrue(smaller <= standard, "a smaller font is never taller");
        var multiLine = new IdmlTemplateGenerator.Question("01",
                "When propene reacts with HBr in the presence of peroxide, what product is formed?",
                List.of("Option A", "Option B", "Option C", "Option D"),
                null, null, false);
        double multiAt15 = IdmlLayoutEstimator.height(multiLine, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, IdmlFormat.standard(15));
        double multiAt9 = IdmlLayoutEstimator.height(multiLine, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, IdmlFormat.standard(9));
        assertTrue(multiAt9 < multiAt15, "a multi-line stem wraps fewer lines at a smaller font");
    }

    @Test
    void perQuestionBetweenOptionsAppliesOnlyToThatQuestion() throws IOException {
        var ownBetween = new IdmlFormat.QuestionFormat(null, 4.0, 9.0, null, 3.5);
        IdmlFormat fmt = format(null, null, null, Map.of("02", ownBetween));
        String xml = stories(bilingual(IdmlTemplateGenerator.RowFormat.ONE_ROW, fmt));
        String q1 = cellsContaining(xml, "01.\t").get(0);
        String q2 = cellsContaining(xml, "02.\t").get(0);
        assertTrue(q1.contains("SpaceAfter=\"0\""), "Q01 keeps default option spacing: " + q1);
        assertTrue(q2.contains("SpaceAfter=\"3.5\""), "Q02 gets per-question option spacing: " + q2);

        var q = questions(true).get(1);
        double base = IdmlLayoutEstimator.height(q, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, IdmlFormat.standard(12));
        double withOwn = IdmlLayoutEstimator.height(q, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, fmt);
        // +3 after stem (4 - 1), +3 after options (9 - 6), +3.5 * 3 between options = +16.5 pt
        assertEquals(base + 16.5, withOwn, 0.001);
    }

    @Test
    void bilingualColumnsTakeTheirOwnFontSizes() throws IOException {
        IdmlFormat f = new IdmlFormat(11, null, null, null,
                Map.of("03", new IdmlFormat.QuestionFormat(null, null, null, 14.0)), 12.5);
        String xml = stories(bilingual(IdmlTemplateGenerator.RowFormat.ONE_ROW, f));
        List<String> q1 = cellsContaining(xml, "01.\t");
        String english = q1.stream().filter(c -> c.contains("Sample stem")).findFirst().orElseThrow();
        String hindi = q1.stream().filter(c -> c.contains("नमूना")).findFirst().orElseThrow();
        assertTrue(english.contains("PointSize=\"11\"") && !english.contains("PointSize=\"12.5\""), english);
        assertTrue(hindi.contains("PointSize=\"12.5\"") && hindi.contains("<Leading type=\"unit\">20</Leading>"), hindi);
        String hindi3 = cellsContaining(xml, "03.\t").stream().filter(c -> c.contains("नमूना")).findFirst().orElseThrow();
        assertTrue(hindi3.contains("PointSize=\"14\""), "Q03's own Hindi size: " + hindi3);
        String english3 = cellsContaining(xml, "03.\t").stream().filter(c -> c.contains("Sample stem")).findFirst().orElseThrow();
        assertTrue(english3.contains("PointSize=\"11\""), english3);
    }

    @Test
    void bilingualEstimateMeasuresEachLanguageAtItsOwnSize() {
        var q = questions(true).get(0);
        for (var rowFormat : IdmlTemplateGenerator.RowFormat.values()) {
            double standard = new IdmlLayoutEstimator(12).height(q, IdmlTemplateGenerator.Language.BILINGUAL, rowFormat, false, null);
            assertEquals(standard, IdmlLayoutEstimator.bilingualHeight(q, rowFormat, false, null, 12, 12), 0.001,
                    "equal sizes: the same as before (" + rowFormat + ")");
            assertTrue(IdmlLayoutEstimator.bilingualHeight(q, rowFormat, false, null, 12, 16) > standard, "a larger Hindi size: taller");
        }
        double viaFormat = IdmlLayoutEstimator.height(q, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, false, null, new IdmlFormat(12, null, null, null, Map.of(), 16.0));
        assertEquals(IdmlLayoutEstimator.bilingualHeight(q, IdmlTemplateGenerator.RowFormat.ONE_ROW, false, null, 12, 16), viaFormat, 0.001);
    }

    @Test
    void importAndOptionJumblingStillWorkOnAFormattedFile() throws IOException {
        byte[] paper = bilingual(IdmlTemplateGenerator.RowFormat.ONE_ROW, format(4.0, 9.0, 2.5,
                Map.of("02", new IdmlFormat.QuestionFormat(10.5, null, null))));
        assertEquals(4, reader.parse(paper).questions().size());
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("02", "01", "03", "04"));
        copy.setOptionOrder(List.of("B,C,A,D", "A,B,C,D", "A,B,C,D", "A,B,C,D"));
        String out = stories(new JumblingIdmlAssemblyService().assemble(paper, copy, 0, 0));
        String q1 = cellsContaining(out, "01.\tSample stem 02").get(0);
        assertTrue(q1.contains("<Content>(A)\tOption B</Content>") && q1.contains("PointSize=\"10.5\"") && q1.contains("SpaceAfter=\"2.5\""), q1);
    }

    @Test
    void optionsAlignClearOfNumberingColumnAndEqualizeBilingualHeight() throws IOException {
        var longEnStemLongOptA = new IdmlTemplateGenerator.Question(
                "18",
                "In 1901, Curzon constituted a Commission for irrigation reforms. Who was its chairman?",
                List.of("Due to the company buying it by paying a bribe.", "Moncrieff", "Kitchener", "Alexander"),
                "कर्जन ने 1901 में सिंचाई सुधार आयोग बनाया।",
                List.of("रिश्वत", "मोनक्रीफ", "किचनर", "अलेक्जेण्डर"),
                false
        );
        byte[] idml = generator.generate(List.of(longEnStemLongOptA), IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, IdmlTemplateGenerator.Columns.ONE_COLUMN,
                List.of(1), 0, "t", "S.pdf", null, IdmlFormat.standard(15), null, null);
        String xml = stories(idml);
        List<String> cells = cellsContaining(xml, "18.\t");
        assertEquals(2, cells.size());
        String enCell = cells.get(0);
        String hiCell = cells.get(1);
        // Options sit at LeftIndent="44" FirstLineIndent="-20" (label at 24pt, clear of 0..24pt question number column).
        assertTrue(enCell.contains("LeftIndent=\"44\" FirstLineIndent=\"-20\""), enCell);
        assertTrue(hiCell.contains("LeftIndent=\"44\" FirstLineIndent=\"-20\""), hiCell);
        // Shorter Hindi cell balances 60 pt height difference evenly across stem->(A) and the 3 option gaps (+15 pt each)
        // and justifies vertically so no empty space is left below the shorter Hindi stem or at the bottom.
        assertTrue(hiCell.contains("VerticalJustification=\"JustifyAlign\""), hiCell);
        assertTrue(hiCell.contains("FirstLineIndent=\"-24\" SpaceAfter=\"16\""), "Hindi stem gets 1 + 15 pt: " + hiCell);
        assertTrue(hiCell.contains("SpaceAfter=\"15\""), "Hindi option gaps get 15 pt each: " + hiCell);

        // Jumbling option reordering still works cleanly on the balanced options paragraph.
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("18"));
        copy.setOptionOrder(List.of("B,A,C,D"));
        String jumbled = stories(new JumblingIdmlAssemblyService().assemble(idml, copy, 0, 0));
        String jumbledHi = cellsContaining(jumbled, "मोनक्रीफ").stream().findFirst().orElseThrow();
        assertTrue(jumbledHi.contains("<Content>(A)\tमोनक्रीफ</Content>"), jumbledHi);
        assertTrue(jumbledHi.contains("<Content>(B)\tरिश्वत</Content>"), jumbledHi);
    }

    @Test
    void bilingualDefaultHindiFontSizeIsEnglishPlusThreePoints() throws IOException {
        assertEquals(15.0, IdmlExportService.defaultHindiFontSize(12.0));
        assertEquals(14.0, IdmlExportService.defaultHindiFontSize(11.0));
        assertEquals(21.0, IdmlExportService.defaultHindiFontSize(18.0));

        IdmlFormat f = new IdmlFormat(12.0, null, null, null, Map.of(), IdmlExportService.defaultHindiFontSize(12.0));
        String xml = stories(bilingual(IdmlTemplateGenerator.RowFormat.TWO_ROW, f));
        String english = cellsContaining(xml, "01.\t").stream().filter(c -> c.contains("Sample stem")).findFirst().orElseThrow();
        String hindi = cellsContaining(xml, "01.\t").stream().filter(c -> c.contains("नमूना")).findFirst().orElseThrow();
        assertTrue(english.contains("PointSize=\"12\""), english);
        assertTrue(hindi.contains("PointSize=\"15\""), hindi);
    }
}
