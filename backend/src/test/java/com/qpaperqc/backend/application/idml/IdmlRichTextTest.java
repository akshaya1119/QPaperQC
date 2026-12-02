package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.idml.IdmlRichText.Piece;
import com.qpaperqc.backend.application.idml.IdmlRichText.Position;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class IdmlRichTextTest {

    @Test
    void unicodeSubscriptsBecomeOrdinaryDigitsInSubscriptRuns() {
        assertThat(IdmlRichText.pieces("H₂O and CO₂")).containsExactly(
                new Piece("H", Position.NORMAL), new Piece("2", Position.SUBSCRIPT),
                new Piece("O and CO", Position.NORMAL), new Piece("2", Position.SUBSCRIPT));
    }

    @Test
    void unicodeSuperscriptsBecomeSuperscriptRuns() {
        assertThat(IdmlRichText.pieces("Area = side² cm³, 10⁻⁵")).containsExactly(
                new Piece("Area = side", Position.NORMAL), new Piece("2", Position.SUPERSCRIPT),
                new Piece(" cm", Position.NORMAL), new Piece("3", Position.SUPERSCRIPT),
                new Piece(", 10", Position.NORMAL), new Piece("-5", Position.SUPERSCRIPT));
    }

    @Test
    void simpleMathLosesItsDelimitersAndKeepsItsScripts() {
        assertThat(IdmlRichText.pieces("Solve $x^2$ for $H_2O$")).containsExactly(
                new Piece("Solve x", Position.NORMAL), new Piece("2", Position.SUPERSCRIPT),
                new Piece(" for H", Position.NORMAL), new Piece("2", Position.SUBSCRIPT),
                new Piece("O", Position.NORMAL));
    }

    @Test
    void mathWithoutATextFormKeepsItsLatexWithoutDelimiters() {
        assertThat(IdmlRichText.pieces("Find $\\sum_{i=1}^{n} i$")).containsExactly(
                new Piece("Find \\sum_{i=1}^{n} i", Position.NORMAL));
    }

    @Test
    void plainTextIsOneRunAndHindiIsUntouched() {
        assertThat(IdmlRichText.pieces("ओज़ोन का रासायनिक सूत्र क्या है?"))
                .containsExactly(new Piece("ओज़ोन का रासायनिक सूत्र क्या है?", Position.NORMAL));
    }

    @Test
    void renderWritesInDesignPositionRangesWithLineBreaksOnTheBaseline() {
        String xml = IdmlRichText.render(List.of(new Piece("O", Position.NORMAL), new Piece("2", Position.SUBSCRIPT),
                Piece.lineBreak(), new Piece("a < b", Position.NORMAL)), " PointSize=\"12\"", "");

        assertThat(xml).isEqualTo("""
                <CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="12">
                \t<Content>O</Content>
                </CharacterStyleRange>
                <CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="12" Position="Subscript">
                \t<Content>2</Content>
                </CharacterStyleRange>
                <CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="12">
                \t<Br />
                \t<Content>a &lt; b</Content>
                </CharacterStyleRange>
                """);
    }

    /** 9680 Q29: the options as exported, then jumbled — each subscript stays with its option. */
    @Test
    void exportedSubscriptOptionsSurviveJumblingsOptionReorder() throws IOException {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
        IdmlTemplateGenerator.Question q29 = new IdmlTemplateGenerator.Question("29",
                "What is the chemical formula of ozone ?", List.of("O₂", "CO₂", "H₂O", "O₃"), null, null, false);
        byte[] idml = generator.generate(List.of(q29), IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn", "9680.pdf");

        String story = unzip(idml).entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/") && new String(e.getValue(), StandardCharsets.UTF_8).contains("ozone"))
                .map(e -> new String(e.getValue(), StandardCharsets.UTF_8))
                .findFirst().orElseThrow();

        assertThat(story).doesNotContain("₂").doesNotContain("₃");
        assertThat(story).contains("<Content>29.\tWhat is the chemical formula of ozone ?</Content>");
        assertThat(story).contains("Position=\"Subscript\"");
        assertThat(visibleOptions(story)).isEqualTo("(A)\tO_2|(B)\tCO_2|(C)\tH_2O|(D)\tO_3");

        String jumbled = JumblingIdmlAssemblyService.reorderOptions(story, List.of("D", "C", "B", "A"));
        assertThat(visibleOptions(jumbled)).isEqualTo("(A)\tO_3|(B)\tH_2O|(C)\tCO_2|(D)\tO_2");
    }

    /** The options paragraph read back as text, a subscript run written "_x", options split at line breaks. */
    private static String visibleOptions(String story) {
        int start = story.indexOf("<Content>(A)");
        String region = story.substring(story.lastIndexOf("<CharacterStyleRange", start));
        region = region.substring(0, region.indexOf("</ParagraphStyleRange>"));
        StringBuilder out = new StringBuilder();
        boolean subscript = false;
        var tokens = java.util.regex.Pattern.compile("<CharacterStyleRange[^>]*>|<Content>([^<]*)</Content>|<Br />")
                .matcher(region);
        while (tokens.find()) {
            String t = tokens.group();
            if (t.startsWith("<CharacterStyleRange")) {
                subscript = t.contains("Position=\"Subscript\"");
            } else if (t.startsWith("<Br")) {
                out.append('|');
            } else {
                out.append(subscript ? "_" : "").append(tokens.group(1));
            }
        }
        return out.toString().replaceAll("\\|+$", "");
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        return entries;
    }
}
