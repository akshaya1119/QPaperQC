package com.qpaperqc.backend.application.extraction;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestionPdfExportServiceTest {

    private static QuestionRow q(String n, String lang, String layout, String col, String text, List<String> options, String group) {
        return new QuestionRow(n, lang, text, options, List.of(), null, 3, null, null, group, layout, col);
    }

    @Test
    void rendersABilingualPaperWithPassagesMathsAndUnderlining() throws Exception {
        List<QuestionRow> rows = new ArrayList<>();
        rows.add(q("1", "HINDI", "PAIRED", "LEFT", "जब बालकों का आत्मविश्वास या आत्मसम्मान किसी बाह्य उद्दीपक द्वारा कम होता है, तब बालकों में निम्न में से कौन-सा संवेग उत्पन्न होता है ?",
                List.of("क्रोध", "चिन्ता या भय", "परेशानी", "शर्मीलापन"), null));
        rows.add(q("1", "ENGLISH", "PAIRED", "RIGHT", "When children's self-confidence or self-esteem is reduced by an external stimulus, which emotion is generated in children ?",
                List.of("Anger", "Anxiety or fear", "Trouble", "Shyness"), null));
        rows.add(q("2", "HINDI", "PAIRED", "LEFT", "यदि $x^2 + 2x + 1 = 0$ है, तो $x$ का मान क्या है ?", List.of("$1$", "$-1$", "$2$", "$\\frac{1}{2}$"), null));
        rows.add(q("2", "ENGLISH", "PAIRED", "RIGHT", "If $x^2 + 2x + 1 = 0$, what is the value of $x$ ?", List.of("$1$", "$-1$", "$2$", "$\\frac{1}{2}$"), null));
        StringBuilder poem = new StringBuilder();
        for (int i = 0; i < 70; i++) {
            poem.append("पंक्ति ").append(i + 1).append(": विद्यार्थी क्षेत्र में प्रश्न पूछते हैं और गुरु उत्तर देते हैं।\n");
        }
        rows.add(q("41", "HINDI", "SINGLE", "LEFT", "The boy wants <u>something</u>. The underlined is a/an :",
                List.of("adverb phrase", "demonstrative pronoun", "reflexive pronoun", "Noun phrase"), "G1"));
        rows.add(q("42", "HINDI", "SINGLE", "RIGHT", "कविता के अनुसार गुरु क्या करते हैं ?", List.of("प्रश्न पूछते हैं", "उत्तर देते हैं", "पढ़ते हैं", "लिखते हैं"), "G1"));
        rows.add(q("5", "GUJARATI", "SINGLE", "LEFT", "વિદ્યાર્થી ક્ષેત્ર પ્રશ્ન", List.of("ક", "ખ", "ગ", "ઘ"), null));
        List<QuestionGroupRow> groups = List.of(new QuestionGroupRow("G1", "PASSAGE", "HINDI", "कविता पढ़कर प्रश्न 41–42 के उत्तर दीजिए :", poem.toString(), 3, null));

        byte[] pdf = new QuestionPdfExportService(new EquationImageRenderer()).export(rows, groups,
                new QuestionPdfExportService.Header("XXVI-1 (A)-compressed.pdf", "TESTING · Multiple · 171020260032"));

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertTrue(doc.getNumberOfPages() >= 2, "long passage should continue onto another page");
        }
        String out = System.getProperty("pdfOut");
        if (out != null) {
            Files.write(Path.of(out), pdf);
        }
    }
}
