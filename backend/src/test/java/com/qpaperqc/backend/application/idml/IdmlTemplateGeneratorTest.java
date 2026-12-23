package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Structural regression test for the Java port of generate_template_v2.py. Does not (cannot)
 * verify real InDesign rendering — that was validated by hand for the reference Python script via
 * real round-trips. This only guards against the port silently drifting from that reference:
 * well-formed XML, mimetype-first-and-stored, correct Section/row-count bookkeeping.
 */
class IdmlTemplateGeneratorTest {

    private final IdmlTemplateGenerator generator =
            new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));

    @Test
    void bilingualTwoRowWithImages_producesWellFormedPackageWithExpectedStructure() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false),
                question("02", true),
                question("03", false),
                question("04", true)
        );

        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-1", "Sample Manuscript.pdf");

        Map<String, byte[]> entries = unzip(idml);

        // mimetype must be first entry and stored (uncompressed).
        assertEquals("mimetype", firstEntryName(idml));
        assertTrue(entries.containsKey("mimetype"));

        // Every .xml entry must be well-formed.
        for (var entry : entries.entrySet()) {
            if (entry.getKey().endsWith(".xml")) {
                assertWellFormed(entry.getKey(), entry.getValue());
            }
        }

        // Exactly one page for 4 questions at 4/page, Section reflects that.
        String designmap = new String(entries.get("designmap.xml"));
        Matcher sectionMatcher = Pattern.compile("<Section Self=\"ub5\"[^>]*/?>").matcher(designmap);
        assertTrue(sectionMatcher.find(), "Section ub5 must be present");
        assertTrue(sectionMatcher.group(0).contains("Length=\"1\""), "single page expected for 4 questions at 4/page");

        // One Spread, one Story for the table.
        long spreadCount = entries.keySet().stream().filter(k -> k.startsWith("Spreads/Spread_")).count();
        assertEquals(1, spreadCount);

        // Every Spread and Story referenced in designmap.xml must exist in the package (and stale donor Story_u12c must be gone).
        assertDesignmapReferencesExist(designmap, entries);

        // Table row layout: Q1 (no image) = stem+options = 2 rows, Q2 (image) = stem+image+options
        // = 3 rows, Q3 = 2, Q4 = 3 -> 10 rows total, and both columns of each image row must be
        // present (the actual bug this session's real-round-trip testing caught and fixed).
        String tableStory = entries.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_") && new String(e.getValue()).contains("<Table "))
                .findFirst()
                .map(e -> new String(e.getValue()))
                .orElseThrow(() -> new AssertionError("no Story containing a Table was found"));
        int rowCount = countOccurrences(tableStory, "<Row Self=");
        assertEquals(10, rowCount, "2 (Q1) + 3 (Q2) + 2 (Q3) + 3 (Q4) = 10 rows");

        Map<String, Boolean> cellIsImage = new HashMap<>();
        Matcher cellMatcher = Pattern.compile("<Cell Self=\"[^\"]*\" Name=\"([^\"]*)\"[^>]*>(.*?)</Cell>", Pattern.DOTALL)
                .matcher(tableStory);
        while (cellMatcher.find()) {
            cellIsImage.put(cellMatcher.group(1), cellMatcher.group(2).contains("<Rectangle "));
        }
        // Row layout: Q1 stem=0,options=1 (2 rows) / Q2 stem=2,image=3,options=4 (3 rows) /
        // Q3 stem=5,options=6 (2 rows) / Q4 stem=7,image=8,options=9 (3 rows) -> Q2's image row is 3.
        assertTrue(cellIsImage.get("0:3"), "Q2 English image cell must contain the placeholder Rectangle");
        assertTrue(cellIsImage.get("1:3"), "Q2 Hindi image cell must contain the placeholder Rectangle");

        // World-Ready Composer applied to Hindi styles only, English left untouched.
        String styles = new String(entries.get("Resources/Styles.xml"));
        assertEquals("HL Composer Optyca", composerValue(styles, "Number Hindi"));
        assertEquals("HL Composer Optyca", composerValue(styles, "Option Hindi Style"));
        assertEquals("HL Composer", composerValue(styles, "English"));
        assertEquals("HL Composer", composerValue(styles, "number"));
    }

    @Test
    void singleLanguage_withRoughWorkPages_producesExpectedPageCount() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false),
                question("04", false), question("05", false)
        );

        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 3, 1, "txn-2", "Sample Manuscript.pdf");

        Map<String, byte[]> entries = unzip(idml);
        long spreadCount = entries.keySet().stream().filter(k -> k.startsWith("Spreads/Spread_")).count();
        // ceil(5/3) = 2 content pages + 1 rough-work page = 3.
        assertEquals(3, spreadCount);

        String designmap = new String(entries.get("designmap.xml"));
        assertDesignmapReferencesExist(designmap, entries);
        Matcher sectionMatcher = Pattern.compile("<Section Self=\"ub5\"[^>]*/?>").matcher(designmap);
        assertTrue(sectionMatcher.find());
        assertTrue(sectionMatcher.group(0).contains("Length=\"3\""));

        boolean hasRoughWork = entries.values().stream()
                .anyMatch(bytes -> new String(bytes).contains("FOR ROUGH WORK ONLY"));
        assertTrue(hasRoughWork);
    }

    @Test
    void ampersandsAndControlCharactersInOptionsStillGiveWellFormedXml() throws Exception {
        IdmlTemplateGenerator.Question q = new IdmlTemplateGenerator.Question("1", "Pick one <of these> & more\f",
                List.of("Only (A)", "Only (B)", "Both (A) & (B)", "Neither (A) &(B)"),
                "एक चुनें", List.of("केवल (A)", "केवल (B)", "(A) व (B) दोनों", "दोनों नहीं"), false);
        for (IdmlTemplateGenerator.Language language : IdmlTemplateGenerator.Language.values()) {
            byte[] idml = generator.generate(List.of(q), language, IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn", "Sample.pdf");
            for (Map.Entry<String, byte[]> entry : unzip(idml).entrySet()) {
                if (entry.getKey().endsWith(".xml")) {
                    DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(entry.getValue()));
                }
            }
            String stories = unzip(idml).entrySet().stream().filter(e -> e.getKey().startsWith("Stories/"))
                    .map(e -> new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8)).reduce("", String::concat);
            assertTrue(stories.contains("Both (A) &amp; (B)"), language + " option & escaped");
        }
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

    private static void assertDesignmapReferencesExist(String designmap, Map<String, byte[]> entries) {
        Matcher refMatcher = Pattern.compile("<idPkg:(?:Spread|Story) src=\"([^\"]*)\"").matcher(designmap);
        int count = 0;
        while (refMatcher.find()) {
            String src = refMatcher.group(1);
            assertTrue(entries.containsKey(src), "designmap.xml references missing component: " + src);
            count++;
        }
        assertTrue(count > 0, "designmap.xml should reference generated Spread/Story files");
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), zis.readAllBytes());
            }
        }
        return entries;
    }

    private static String firstEntryName(byte[] zipBytes) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry first = zis.getNextEntry();
            return first != null ? first.getName() : null;
        }
    }

    private static void assertWellFormed(String name, byte[] xml) {
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml));
            assertTrue(doc.getDocumentElement() != null, name + " should have a root element");
        } catch (Exception e) {
            throw new AssertionError(name + " is not well-formed XML: " + e.getMessage(), e);
        }
    }

    private static String composerValue(String stylesXml, String styleName) {
        Matcher matcher = Pattern.compile(
                "<ParagraphStyle Self=\"ParagraphStyle/" + Pattern.quote(styleName) + "\"[^>]*Composer=\"([^\"]*)\"")
                .matcher(stylesXml);
        assertTrue(matcher.find(), "ParagraphStyle '" + styleName + "' not found");
        return matcher.group(1);
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) != -1) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    @Test
    void roughWorkPagesFourSplitsTwoFrontAndTwoBack() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false)
        );

        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 2, 4, "txn-4rw", "Sample Manuscript.pdf");

        Map<String, byte[]> entries = unzip(idml);
        long spreadCount = entries.keySet().stream().filter(k -> k.startsWith("Spreads/Spread_")).count();
        assertEquals(6, spreadCount, "2 front + 2 content + 2 back = 6 pages");

        IdmlPackageReader.ParsedPackage parsed = new IdmlPackageReader().parse(idml);
        assertEquals(6, parsed.actualPageCount());
        assertEquals(2, parsed.contentPages().size());
        assertEquals(2, parsed.contentPages().get(0).pageIndex(), "questions start on page 3 (0-based index 2)");
        assertEquals(3, parsed.contentPages().get(1).pageIndex());
    }
}
