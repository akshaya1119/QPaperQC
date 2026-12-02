package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperTypeProcessorMixedTest {

    private static List<ExtractedQuestion> questionsIn(String... languages) {
        List<ExtractedQuestion> questions = new ArrayList<>();
        int n = 1;
        for (String language : languages) {
            ExtractedQuestion q = new ExtractedQuestion();
            q.setQuestionNumber(String.valueOf(n++));
            q.setLanguage(language);
            questions.add(q);
        }
        return questions;
    }

    private static List<DetectedQcError> run(String field1, List<ExtractedQuestion> questions) {
        PaperConfigMaster config = new PaperConfigMaster();
        config.setPaperType("MIXED");
        config.setField1(field1);
        QcProcessingContext context = new QcProcessingContext("PM-1", UUID.randomUUID(), "Multiple", "tester", "BILINGUAL",
                config, null, new LinkedHashSet<>(), List.of());
        return new PaperTypeProcessor().process(questions, null, context, false);
    }

    @Test
    void allListedLanguagesPresentPasses() {
        assertTrue(run("Hindi, English, Sanskrit, Urdu", questionsIn("HINDI", "ENGLISH", "SANSKRIT", "URDU")).isEmpty());
    }

    @Test
    void missingAndUnlistedLanguagesAreReported() {
        List<DetectedQcError> errors = run("Hindi, English, Sanskrit, Urdu", questionsIn("HINDI", "ENGLISH", "SANSKRIT", "MARATHI"));

        assertTrue(errors.stream().anyMatch(e -> e.description().contains("expects \"Urdu\"")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.description().contains("\"MARATHI\"")), errors.toString());
    }

    @Test
    void field1MustListAtLeastTwoLanguagesForMixed() {
        List<DetectedQcError> errors = run("Hindi", questionsIn("HINDI"));

        assertEquals(1, errors.size());
        assertEquals("PAPER_CONFIG_FIELD1_INVALID", errors.get(0).category());
    }
}
