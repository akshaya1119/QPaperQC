package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JumblingIdmlAssemblyServiceTest {

    private final IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
    private final IdmlPackageReader reader = new IdmlPackageReader();
    private final JumblingIdmlAssemblyService assemblyService = new JumblingIdmlAssemblyService();

    // ==================== pure text-rewrite primitives ====================

    @Test
    void renumberStem_rewritesOnlyTheLeadingNumberPrefix() {
        String fragment = "<Content>05.\tWhat is 2+2?</Content>";
        String result = JumblingIdmlAssemblyService.renumberStem(fragment, "01");
        assertEquals("<Content>01.\tWhat is 2+2?</Content>", result);
    }

    @Test
    void renumberStem_isANoOpWhenNoStemPatternPresent() {
        String fragment = "<Content>(A)\tSome option text</Content>";
        assertEquals(fragment, JumblingIdmlAssemblyService.renumberStem(fragment, "99"));
    }

    @Test
    void reorderOptions_matchesTheUsersWorkedExample() {
        // B,C on a 4-option question -> perm [B,C,A,D] (mirrors the Logic 3 worked example).
        String fragment = "<Content>(A)\tOption A text</Content>\n\t\t\t\t\t\t\t\t<Br />\n\t\t\t\t\t\t\t\t"
                + "<Content>(B)\tOption B text</Content>\n\t\t\t\t\t\t\t\t<Br />\n\t\t\t\t\t\t\t\t"
                + "<Content>(C)\tOption C text</Content>\n\t\t\t\t\t\t\t\t<Br />\n\t\t\t\t\t\t\t\t"
                + "<Content>(D)\tOption D text</Content>";

        String result = JumblingIdmlAssemblyService.reorderOptions(fragment, List.of("B", "C", "A", "D"));

        assertTrue(result.contains("<Content>(A)\tOption B text</Content>"), result);
        assertTrue(result.contains("<Content>(B)\tOption C text</Content>"), result);
        assertTrue(result.contains("<Content>(C)\tOption A text</Content>"), result);
        assertTrue(result.contains("<Content>(D)\tOption D text</Content>"), result);
        // New order in the rebuilt string: B-text, C-text, A-text, D-text.
        int posB = result.indexOf("Option B text");
        int posC = result.indexOf("Option C text");
        int posA = result.indexOf("Option A text");
        int posD = result.indexOf("Option D text");
        assertTrue(posB < posC && posC < posA && posA < posD, result);
    }

    @Test
    void reorderOptions_dropsLettersTheQuestionDoesNotHave() {
        String fragment = "<Content>(A)\tOnly A</Content>\n\t\t\t\t\t\t\t\t<Br />\n\t\t\t\t\t\t\t\t"
                + "<Content>(B)\tOnly B</Content>";
        // Full order references D (not present on this 2-option question) -> silently dropped.
        String result = JumblingIdmlAssemblyService.reorderOptions(fragment, List.of("B", "D", "A"));
        assertTrue(result.contains("<Content>(A)\tOnly B</Content>"), result);
        assertTrue(result.contains("<Content>(B)\tOnly A</Content>"), result);
        assertFalse(result.contains("(C)"), result);
    }

    @Test
    void reorderOptions_isANoOpWhenNoOptionPatternPresent() {
        String fragment = "<Content>05.\tA stem, not an option</Content>";
        assertEquals(fragment, JumblingIdmlAssemblyService.reorderOptions(fragment, List.of("A", "B")));
    }

    /** Exactly what InDesign wrote for a real reviewed paper: option (C) "Improve Learning" with the
     * word "Learning" set in italics — split across style ranges, with the line break before (D)
     * moved into a third range. Every word and its formatting must survive the reorder. */
    private static final String REVIEWED_OPTIONS = """
            <ParagraphStyleRange AppliedParagraphStyle="ParagraphStyle/English" LeftIndent="20" FirstLineIndent="-20">
            	<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="12">
            		<Content>(A)	Provide Promotion only</Content>
            		<Br />
            		<Content>(B)	Granting a Certificate</Content>
            		<Br />
            		<Content>(C)	Improve</Content>
            	</CharacterStyleRange>
            	<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" FontStyle="Italic" PointSize="14">
            		<Properties>
            			<AppliedFont type="string">Arial</AppliedFont>
            		</Properties>
            		<Content> Learning</Content>
            	</CharacterStyleRange>
            	<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="12">
            		<Br />
            		<Content>(D)	Assigning Rank to Students</Content>
            	</CharacterStyleRange>
            	<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="3">
            		<Br />
            	</CharacterStyleRange>
            </ParagraphStyleRange>""";

    @Test
    void reorderOptions_keepsEveryFormattedPieceWithItsOption() {
        String result = JumblingIdmlAssemblyService.reorderOptions(REVIEWED_OPTIONS, List.of("B", "A", "D", "C"));
        String text = String.join("|", Pattern.compile("<Content>(.*?)</Content>").matcher(result).results()
                .map(r -> r.group(1)).toList());

        // New order B, A, D, C — and C keeps its italic " Learning".
        assertEquals("(A)\tGranting a Certificate|(B)\tProvide Promotion only|(C)\tAssigning Rank to Students|(D)\tImprove| Learning", text);
        int italic = result.indexOf("FontStyle=\"Italic\"");
        assertTrue(italic > result.indexOf("(D)\tImprove"), result);
        assertTrue(result.indexOf("<Content> Learning</Content>") > italic, result);
        assertTrue(result.contains("<AppliedFont type=\"string\">Arial</AppliedFont>"), result);
        // Three line breaks between four options, and the paragraph's closing 3pt break still last.
        assertEquals(4, result.split("<Br />", -1).length - 1, result);
        assertTrue(result.lastIndexOf("PointSize=\"3\"") > result.indexOf("<Content> Learning</Content>"), result);
    }

    @Test
    void reorderOptions_movesAnAnchoredImageWithItsOption() {
        String fragment = "<CharacterStyleRange A=\"1\"><Content>(A)\tFirst</Content><Br />"
                + "<Content>(B)\tSecond with figure</Content><Rectangle Self=\"r1\"><Image Self=\"i1\"/></Rectangle><Br />"
                + "<Content>(C)\tThird</Content></CharacterStyleRange>";
        String result = JumblingIdmlAssemblyService.reorderOptions(fragment, List.of("B", "C", "A"));
        assertTrue(result.indexOf("(A)\tSecond with figure") < result.indexOf("<Rectangle Self=\"r1\">"), result);
        assertTrue(result.indexOf("<Rectangle Self=\"r1\">") < result.indexOf("(B)\tThird"), result);
    }

    // ==================== structural round-trip: generator output -> assemble -> reader ====================

    @Test
    void assemble_pageOnlyReorder_producesAStructurallyValidPackageWithUnchangedTotals() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 2, 0, "txn-1", "Sample.pdf");

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(2, 1)); // swap the two pages
        copy.setQuestionOrder(List.of("03", "04", "01", "02")); // page 2's questions first, unchanged within-page order
        copy.setOptionOrder(List.of());

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(assembled);
        assertEquals(2, parsed.actualPageCount());
        assertEquals(4, parsed.questions().size());

        // The real regression this test caught: numbering is global, not page-relative — a page
        // that only *moved* (its own within-page order unchanged) must still get its questions
        // renumbered to match their new global position, not keep their old numbers.
        Map<String, String> newNumberByStemText = newNumberByStemText(assembled);
        assertEquals("01", newNumberByStemText.get("Sample stem 03"));
        assertEquals("02", newNumberByStemText.get("Sample stem 04"));
        assertEquals("03", newNumberByStemText.get("Sample stem 01"));
        assertEquals("04", newNumberByStemText.get("Sample stem 02"));
    }

    @Test
    void assemble_withinPageQuestionReorder_renumbersQuestionsCorrectly() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-2", "Sample.pdf");

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("02", "03", "01", "04")); // within-page reorder
        copy.setOptionOrder(List.of());

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(assembled);
        assertEquals(1, parsed.actualPageCount());
        assertEquals(4, parsed.questions().size());

        Map<String, String> newNumberByStemText = newNumberByStemText(assembled);
        assertEquals("01", newNumberByStemText.get("Sample stem 02"));
        assertEquals("02", newNumberByStemText.get("Sample stem 03"));
        assertEquals("03", newNumberByStemText.get("Sample stem 01"));
        assertEquals("04", newNumberByStemText.get("Sample stem 04"));
    }

    @Test
    void assemble_singleLanguage_pageAndQuestionReorder() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 2, 0, "txn-3", "Sample.pdf");

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(2, 1));
        copy.setQuestionOrder(List.of("04", "03", "01", "02")); // page 2's questions, reversed within-page too
        copy.setOptionOrder(List.of());

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(assembled);
        assertEquals(2, parsed.actualPageCount());
        assertEquals(4, parsed.questions().size());

        Map<String, String> newNumberByStemText = newNumberByStemText(assembled);
        assertEquals("01", newNumberByStemText.get("Sample stem 04"));
        assertEquals("02", newNumberByStemText.get("Sample stem 03"));
        assertEquals("03", newNumberByStemText.get("Sample stem 01"));
        assertEquals("04", newNumberByStemText.get("Sample stem 02"));
    }

    /** A visual-QC reviewer made Q02's box taller in InDesign (moving Q03 down); after jumbling, every question keeps
     * its own box height, the boxes stack from the page's original top with the original gaps, and
     * none overlap. */
    @Test
    void assemble_singleLanguage_keepsEachQuestionsBoxHeight() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false));
        byte[] generated = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 3, 0, "txn-h", "Sample.pdf");

        Map<String, byte[]> files = unzipAll(generated);
        String q02Story = storyIdContaining(files, "Sample stem 02");
        String q03Story = storyIdContaining(files, "Sample stem 03");
        Map<String, double[]> before = frameBoxes(files);
        double slotHeight = before.get(q02Story)[1];
        double taller = slotHeight + 40;
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (e.getKey().startsWith("Spreads/")) {
                String xml = new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8);
                xml = java.util.regex.Pattern.compile("(<TextFrame [^>]*ParentStory=\"" + q02Story + "\".*?</TextFrame>)", java.util.regex.Pattern.DOTALL)
                        .matcher(xml).replaceFirst(r -> java.util.regex.Matcher.quoteReplacement(
                                r.group(1).replace(" " + formatted(slotHeight) + "\"", " " + formatted(taller) + "\"")));
                // …and moved Q03 down by the same amount so the two don't overlap.
                java.util.regex.Matcher q03 = java.util.regex.Pattern.compile(
                        "(<TextFrame [^>]*ParentStory=\"" + q03Story + "\"[^>]*ItemTransform=\"1 0 0 1 [\\-0-9.]+ )([\\-0-9.]+)\"").matcher(xml);
                if (q03.find()) {
                    xml = xml.substring(0, q03.start(2)) + (Double.parseDouble(q03.group(2)) + 40) + xml.substring(q03.end(2));
                }
                e.setValue(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        byte[] donor = zipAll(files);
        double pageTop = frameBoxes(files).values().stream().mapToDouble(b -> b[0]).min().orElseThrow();

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("02", "03", "01"));
        copy.setOptionOrder(List.of());

        Map<String, byte[]> out = unzipAll(assemblyService.assemble(donor, copy, 0, 0));
        Map<String, double[]> after = frameBoxes(out);
        double[] first = after.get(storyIdContaining(out, "Sample stem 02"));
        double[] second = after.get(storyIdContaining(out, "Sample stem 03"));
        double[] third = after.get(storyIdContaining(out, "Sample stem 01"));

        assertEquals(taller, first[1], 0.001, "the reviewer's taller box is kept");
        assertEquals(slotHeight, second[1], 0.001);
        assertEquals(slotHeight, third[1], 0.001);
        assertEquals(pageTop, first[0], 0.001, "stacking starts where the page's first box was");
        double gap = 10; // the generator's gap between slots
        assertEquals(first[0] + first[1] + gap, second[0], 0.001, "no overlap: the next box starts below the taller one");
        assertEquals(second[0] + second[1] + gap, third[0], 0.001);
    }

    private static String spreadContaining(Map<String, byte[]> files, String storyId) {
        return files.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Spreads/"))
                .map(e -> new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8))
                .filter(x -> x.contains("ParentStory=\"" + storyId + "\""))
                .findFirst().orElseThrow();
    }

    private static String formatted(double value) {
        return value == Math.rint(value) ? String.valueOf(value) : String.valueOf(value);
    }

    private static Map<String, byte[]> unzipAll(byte[] zip) throws IOException {
        Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        return files;
    }

    private static byte[] zipAll(Map<String, byte[]> files) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                zos.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static String storyIdContaining(Map<String, byte[]> files, String text) {
        return files.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_") && new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8).contains(text))
                .map(e -> e.getKey().substring("Stories/Story_".length(), e.getKey().length() - ".xml".length()))
                .findFirst().orElseThrow();
    }

    /** story id → {top, height} of its text frame, in spread coordinates. */
    private static Map<String, double[]> frameBoxes(Map<String, byte[]> files) {
        Map<String, double[]> boxes = new java.util.HashMap<>();
        java.util.regex.Pattern frame = java.util.regex.Pattern.compile(
                "<TextFrame [^>]*ParentStory=\"([^\"]*)\"[^>]*ItemTransform=\"1 0 0 1 [\\-0-9.]+ ([\\-0-9.]+)\"[^>]*>(.*?)</TextFrame>",
                java.util.regex.Pattern.DOTALL);
        java.util.regex.Pattern anchorY = java.util.regex.Pattern.compile("<PathPointType Anchor=\"[\\-0-9.]+ ([\\-0-9.]+)\"");
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (!e.getKey().startsWith("Spreads/")) {
                continue;
            }
            java.util.regex.Matcher m = frame.matcher(new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8));
            while (m.find()) {
                double min = Double.MAX_VALUE;
                double max = -Double.MAX_VALUE;
                java.util.regex.Matcher a = anchorY.matcher(m.group(3));
                while (a.find()) {
                    min = Math.min(min, Double.parseDouble(a.group(1)));
                    max = Math.max(max, Double.parseDouble(a.group(1)));
                }
                double y = Double.parseDouble(m.group(2));
                boxes.put(m.group(1), new double[] {y + min, max - min});
            }
        }
        return boxes;
    }

    // ==================== questions re-filled across pages (As Per Excel) ====================

    private static JumblingRunCopy plannedCopy(List<String> order, List<Integer> pageSizes) {
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(java.util.stream.IntStream.rangeClosed(1, pageSizes.size()).boxed().toList());
        copy.setQuestionOrder(order);
        copy.setPageSizes(pageSizes);
        copy.setOptionOrder(List.of());
        return copy;
    }

    @Test
    void assemble_crossPage_single_movesWholeQuestionsOntoOtherPages() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false),
                question("05", false), question("06", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 3, 0, "txn-x1", "Sample.pdf");

        // Page 1 takes 05,06 and 01 (one from the other page's group), page 2 takes 02,03,04.
        byte[] assembled = assemblyService.assemble(donor,
                plannedCopy(List.of("05", "06", "01", "02", "03", "04"), List.of(3, 3)), 0, 0);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(assembled);
        assertEquals(2, parsed.actualPageCount());
        assertEquals(6, parsed.questions().size());
        Map<String, String> n = newNumberByStemText(assembled);
        assertEquals("01", n.get("Sample stem 05"));
        assertEquals("03", n.get("Sample stem 01"));
        assertEquals("04", n.get("Sample stem 02"));
        assertEquals("06", n.get("Sample stem 04"));
        Map<String, byte[]> files = unzipAll(assembled);
        Map<String, double[]> boxes = frameBoxes(files);
        double top05 = boxes.get(storyIdContaining(files, "Sample stem 05"))[0];
        double top06 = boxes.get(storyIdContaining(files, "Sample stem 06"))[0];
        double top01 = boxes.get(storyIdContaining(files, "Sample stem 01"))[0];
        double top02 = boxes.get(storyIdContaining(files, "Sample stem 02"))[0];
        assertTrue(top06 > top05 && top01 > top06, "stacked downwards in the sheet's order on page 1");
        assertEquals(top05, top02, 0.001, "page 2 starts at the same top as page 1");
        assertEquals(6, boxes.size(), "every question's frame is placed exactly once");
        // Page 1's spread holds 05's frame, page 2's does not.
        String page1 = spreadContaining(files, storyIdContaining(files, "Sample stem 05"));
        assertTrue(page1.contains(storyIdContaining(files, "Sample stem 01")));
        assertFalse(page1.contains(storyIdContaining(files, "Sample stem 04")));
    }

    @Test
    void tightened_cutsOnlyTheVerticalPaddingDownToTheLimit() {
        String row = "Name=\"0\" TextTopInset=\"6\" TextLeftInset=\"6\" TextBottomInset=\"6\" TextRightInset=\"6\" TopInset=\"6\" BottomInset=\"2\"";
        String out = JumblingIdmlAssemblyService.tightened(row, 4.5);
        assertTrue(out.contains("TextTopInset=\"4.5\"") && out.contains("TextBottomInset=\"4.5\"") && out.contains("TopInset=\"4.5\""), out);
        assertTrue(out.contains("TextLeftInset=\"6\"") && out.contains("TextRightInset=\"6\""), "left/right untouched, so text wraps the same: " + out);
        assertTrue(out.contains("BottomInset=\"2\""), "padding already below the limit is left alone: " + out);
    }

    @Test
    void assemble_crossPage_bilingual_tightSpacingIsWrittenToRowsAndCells() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 2, 0, "txn-x4", "Sample.pdf");
        JumblingRunCopy copy = plannedCopy(List.of("03", "01", "04", "02"), List.of(2, 2));
        copy.setTightSpacing(3.0);

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        assertEquals(4, reader.parse(assembled).questions().size());
        String stories = String.join("", unzipToStrings(assembled).values());
        List<String> rowsAndCells = java.util.regex.Pattern.compile("<(Row|Cell) [^>]*>").matcher(stories).results()
                .map(java.util.regex.MatchResult::group).toList();
        assertFalse(rowsAndCells.isEmpty());
        for (String tag : rowsAndCells) {
            assertFalse(tag.contains("TextTopInset=\"6\"") || tag.contains("TextBottomInset=\"6\""), tag);
        }
        assertTrue(rowsAndCells.stream().anyMatch(t -> t.contains("TextTopInset=\"3\"")), rowsAndCells.get(0));
    }

    @Test
    void assemble_crossPage_optionsMoveOnlyWhereTheCopySaysSo() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 2, 0, "txn-x5", "Sample.pdf");
        Map<String, String> before = unzipToStrings(donor);
        JumblingRunCopy copy = plannedCopy(List.of("03", "01", "04", "02"), List.of(2, 2));
        copy.setOptionOrder(List.of("B,C,A,D", "B,C,A,D", "A,B,C,D", "A,B,C,D")); // page 1 only

        Map<String, String> out = unzipToStrings(assemblyService.assemble(donor, copy, 0, 0));
        String page1 = out.values().stream().filter(x -> x.contains("Sample stem 03")).findFirst().orElseThrow();
        String page2 = out.values().stream().filter(x -> x.contains("Sample stem 04")).findFirst().orElseThrow();
        assertTrue(page1.contains("<Content>(A)\tOption B</Content>"), "page 1 options reordered");
        assertTrue(page2.contains("<Content>(A)\tOption A</Content>") && page2.contains("<Content>(B)\tOption B</Content>"),
                "page 2 keeps A, B, C, D");
        assertFalse(page2.contains("<Content>(A)\tOption B</Content>"));
        assertTrue(before.size() > 0);
    }

    @Test
    void assemble_crossPage_single_refusesPageTallerThanTheRoom() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false),
                question("05", false), question("06", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 3, 0, "txn-x3", "Sample.pdf");
        // Each question here is a third of a page; four on one page can't fit.
        IllegalStateException ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> assemblyService.assemble(donor,
                        plannedCopy(List.of("06", "05", "04", "03", "02", "01"), List.of(4, 2)), 0, 0));
        assertTrue(ex.getMessage().contains("taller than a page"), ex.getMessage());
    }

    @Test
    void assemble_crossPage_bilingual_movesRowsAndLeavesAnEmptyTrailingPage() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false),
                question("05", false), question("06", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 3, 0, "txn-x2", "Sample.pdf");

        // Everything fits on the first page; the second page is left with nothing.
        byte[] assembled = assemblyService.assemble(donor,
                plannedCopy(List.of("04", "05", "06", "01", "02", "03"), List.of(6, 0)), 0, 0);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(assembled);
        assertEquals(2, parsed.actualPageCount());
        assertEquals(6, parsed.questions().size());
        Map<String, String> n = newNumberByStemText(assembled);
        assertEquals("01", n.get("Sample stem 04"));
        assertEquals("04", n.get("Sample stem 01"));
        Map<String, byte[]> files = unzipAll(assembled);
        long tables = files.entrySet().stream().filter(e -> e.getKey().startsWith("Stories/")
                && new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8).contains("<Table ")).count();
        assertEquals(1, tables, "the emptied page's table story is gone");
        String designmap = new String(files.get("designmap.xml"), java.nio.charset.StandardCharsets.UTF_8);
        long refs = java.util.regex.Pattern.compile("<idPkg:Story src=\"Stories/Story_[^\"]*\"").matcher(designmap).results().count();
        assertEquals(files.keySet().stream().filter(k -> k.startsWith("Stories/Story_")).count(), refs,
                "designmap lists exactly the stories that exist");
    }

    @Test
    void assemble_optionReorder_rewritesOptionLettersInTheRealAssembledFile() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(question("01", false));
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-4", "Sample.pdf");

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("01"));
        copy.setOptionOrder(List.of("B,C,A,D")); // one entry per question, aligned with questionOrder

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        java.util.Map<String, byte[]> files = new java.util.HashMap<>();
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(assembled))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        String storyXml = files.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_") && new String(e.getValue()).contains("<Table "))
                .map(e -> new String(e.getValue()))
                .findFirst().orElseThrow();

        // Option B's original text now sits in slot A, C's in slot B, A's in slot C, D unchanged.
        assertTrue(storyXml.contains("<Content>(A)\tOption B</Content>"), storyXml);
        assertTrue(storyXml.contains("<Content>(B)\tOption C</Content>"), storyXml);
        assertTrue(storyXml.contains("<Content>(C)\tOption A</Content>"), storyXml);
        assertTrue(storyXml.contains("<Content>(D)\tOption D</Content>"), storyXml);
    }

    @Test
    void assemble_headingRows_stayInTheirSlotWhenQuestionsMove() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        List<IdmlTemplateGenerator.GroupHeading> headings = java.util.Arrays.asList(
                new IdmlTemplateGenerator.GroupHeading("SECTION ONE", "खंड एक"), null,
                new IdmlTemplateGenerator.GroupHeading("SECTION TWO", "खंड दो"), null);
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-h1", "Sample.pdf", headings);

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("02", "03", "01", "04"));
        copy.setOptionOrder(List.of());

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(assembled);
        assertEquals(List.of("01", "02", "03", "04"),
                parsed.questions().stream().map(IdmlPackageReader.ParsedQuestion::questionNumber).toList());
        String story = unzipToStrings(assembled).values().stream().filter(x -> x.contains("<Table ")).findFirst().orElseThrow();
        assertTrue(story.contains("BodyRowCount=\"12\""), "4 heading rows + 4 stem + 4 option rows");
        // Cells are written in row order: each heading is still above the same slot.
        int one = story.indexOf("SECTION ONE");
        int stem2 = story.indexOf("Sample stem 02");
        int stem3 = story.indexOf("Sample stem 03");
        int two = story.indexOf("SECTION TWO");
        int stem1 = story.indexOf("Sample stem 01");
        assertTrue(one >= 0 && one < stem2 && stem2 < stem3 && stem3 < two && two < stem1, story);
        assertEquals(one, story.lastIndexOf("SECTION ONE"), "heading written once");
        assertEquals("01", newNumberByStemText(assembled).get("Sample stem 02"));
    }

    @Test
    void assemble_singleLanguageHeadings_moveToWhicheverQuestionTakesTheSlot() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false));
        List<IdmlTemplateGenerator.GroupHeading> headings = java.util.Arrays.asList(
                new IdmlTemplateGenerator.GroupHeading("SECTION ONE", null), null,
                new IdmlTemplateGenerator.GroupHeading("SECTION TWO", null), null);
        byte[] donor = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 2, 0, "txn-h2", "Sample.pdf", headings);

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(2, 1));
        copy.setQuestionOrder(List.of("04", "03", "01", "02"));
        copy.setOptionOrder(List.of());

        byte[] assembled = assemblyService.assemble(donor, copy, 0, 0);

        Map<String, String> stories = unzipToStrings(assembled);
        String story4 = stories.values().stream().filter(x -> x.contains("Sample stem 04")).findFirst().orElseThrow();
        String story3 = stories.values().stream().filter(x -> x.contains("Sample stem 03")).findFirst().orElseThrow();
        assertTrue(story4.indexOf("SECTION TWO") >= 0 && story4.indexOf("SECTION TWO") < story4.indexOf("Sample stem 04"), story4);
        assertFalse(story3.contains("SECTION TWO"), story3);
        assertEquals("01", newNumberByStemText(assembled).get("Sample stem 04"));
        assertEquals("02", newNumberByStemText(assembled).get("Sample stem 03"));
        assertEquals(4, reader.parse(assembled).questions().size());
    }

    private static Map<String, String> unzipToStrings(byte[] zip) throws IOException {
        Map<String, String> result = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().startsWith("Stories/")) {
                    result.put(entry.getName(), new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        }
        return result;
    }

    /** Maps each question's fixed, traceable stem text (e.g. "Sample stem 03") to whatever new
     * number now prefixes it in the assembled file — the stem text never changes on reorder, only
     * its number prefix, so this is the right anchor for asserting exact renumbering, not just
     * "the right set of numbers exists somewhere" (which would miss numbering mistakes entirely). */
    private static Map<String, String> newNumberByStemText(byte[] assembled) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(assembled))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        Pattern stemPattern = Pattern.compile("<Content>(\\d+)\\.\\t(Sample stem \\d+)</Content>");
        Map<String, String> result = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (!entry.getKey().startsWith("Stories/Story_")) {
                continue;
            }
            Matcher m = stemPattern.matcher(new String(entry.getValue()));
            while (m.find()) {
                result.put(m.group(2), m.group(1));
            }
        }
        return result;
    }

    private static IdmlTemplateGenerator.Question question(String number, boolean hasImage) {
        return new IdmlTemplateGenerator.Question(
                number,
                "Sample stem " + number,
                List.of("Option A", "Option B", "Option C", "Option D"),
                "नमूना प्रश्न " + number,
                List.of("विकल्प A", "विकल्प B", "विकल्प C", "विकल्प D"),
                hasImage
        );
    }
}
