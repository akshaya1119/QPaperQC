package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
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

/** Passage/figure groups are labelled in the file, so the InDesign script can keep a group together. */
class GroupLabelIdmlTest {

    private final IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
    private final IdmlPackageReader reader = new IdmlPackageReader();
    private final JumblingIdmlAssemblyService assembly = new JumblingIdmlAssemblyService();

    // Q02–Q04 are group 7; the rest are in no group.
    private static final List<Integer> GROUPS = Arrays.asList(null, 7, 7, 7, null, null);

    private static List<IdmlTemplateGenerator.Question> questions(boolean bilingual) {
        List<IdmlTemplateGenerator.Question> qs = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            String n = String.format("%02d", i);
            qs.add(new IdmlTemplateGenerator.Question(n, "Sample stem " + n, List.of("Option A", "Option B", "Option C", "Option D"),
                    bilingual ? "नमूना " + n : null, bilingual ? List.of("क", "ख", "ग", "घ") : null, false));
        }
        return qs;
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

    /** Question number -> group label found on its table cells or its box (absent: no label). */
    private static Map<String, String> labels(byte[] idml) throws IOException {
        Map<String, String> files = unzip(idml);
        Map<String, String> result = new LinkedHashMap<>();
        Pattern label = Pattern.compile("<KeyValuePair Key=\"qpaperqcGroup\" Value=\"(\\d+)\"");
        Pattern stem = Pattern.compile("<Content>(\\d+)\\.\\t");
        Pattern cell = Pattern.compile("<Cell [^>]*>(.*?)</Cell>", Pattern.DOTALL);
        for (Map.Entry<String, String> e : files.entrySet()) {
            if (e.getKey().startsWith("Stories/")) {
                Matcher c = cell.matcher(e.getValue());
                while (c.find()) {
                    Matcher s = stem.matcher(c.group(1));
                    Matcher l = label.matcher(c.group(1));
                    if (s.find() && l.find()) {
                        result.put(s.group(1), l.group(1));
                    }
                }
            }
        }
        Pattern frame = Pattern.compile("<TextFrame [^>]*ParentStory=\"([^\"]*)\"[^>]*>(.*?)</TextFrame>", Pattern.DOTALL);
        for (Map.Entry<String, String> e : files.entrySet()) {
            if (e.getKey().startsWith("Spreads/")) {
                Matcher f = frame.matcher(e.getValue());
                while (f.find()) {
                    Matcher l = label.matcher(f.group(2));
                    String story = files.get("Stories/Story_" + f.group(1) + ".xml");
                    Matcher s = story == null ? null : stem.matcher(story);
                    if (l.find() && s != null && s.find()) {
                        result.put(s.group(1), l.group(1));
                    }
                }
            }
        }
        return result;
    }

    private static Map<String, String> expected(String... questionNumbers) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String q : questionNumbers) {
            m.put(q, "7");
        }
        return m;
    }

    @Test
    void oneColumnBoxesAreLabelled() throws IOException {
        byte[] paper = generator.generate(questions(false), IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(3, 3), 0, "t", "S.pdf", null, 12, Collections.nCopies(6, 100.0), GROUPS);
        assertEquals(expected("02", "03", "04"), labels(paper));
        assertEquals(6, reader.parse(paper).questions().size(), "import reads the labelled file as before");
    }

    @Test
    void bilingualTableCellsAreLabelled() throws IOException {
        byte[] paper = generator.generate(questions(true), IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.TWO_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(3, 3), 0, "t", "S.pdf", null, 12, null, GROUPS);
        assertEquals(expected("02", "03", "04"), labels(paper));
        assertEquals(6, reader.parse(paper).questions().size());
        // Every cell of a grouped question carries it (both languages, text and options rows).
        String story = unzip(paper).values().stream().filter(x -> x.contains("Sample stem 03")).findFirst().orElseThrow();
        Matcher cells = Pattern.compile("<Cell [^>]*>(.*?)</Cell>", Pattern.DOTALL).matcher(story);
        int labelled = 0;
        while (cells.find()) {
            if (cells.group(1).contains("qpaperqcGroup")) {
                labelled++;
            }
        }
        assertEquals(8, labelled, "Q02 and Q03 on page 1: 2 rows x 2 languages each");
    }

    @Test
    void twoColumnTableCellsAreLabelledAndJumblingKeepsTheLabels() throws IOException {
        byte[] paper = generator.generate(questions(false), IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.TWO_COLUMN, List.of(6), 0, "t", "S.pdf", null, 12, Collections.nCopies(6, 140.0), GROUPS);
        assertEquals(expected("02", "03", "04"), labels(paper));

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("06", "05", "04", "03", "02", "01")); // reversed: old 02–04 become 03–05
        copy.setOptionOrder(List.of());
        assertEquals(expected("03", "04", "05"), labels(assembly.assemble(paper, copy, 0, 0)));
    }

    @Test
    void noGroupsNoLabels() throws IOException {
        byte[] paper = generator.generate(questions(false), IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(3, 3), 0, "t", "S.pdf", null, 12, Collections.nCopies(6, 100.0), null);
        assertTrue(labels(paper).isEmpty());
    }
}
