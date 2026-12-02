package com.qpaperqc.backend.application.qc;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 6016.pdf, a Geography paper received as "Hindi": 93 of 100 questions came back off-subject. */
class SubjectMismatchTest {

    @Test
    void mostQuestionsOffSubjectBecomeOnePaperLevelError() {
        List<DetectedQcError> offSubject = new ArrayList<>();
        for (int i = 1; i <= 93; i++) {
            offSubject.add(new DetectedQcError(String.valueOf(i), UUID.randomUUID(), null, "HINDI", "OFF_SUBJECT",
                    null, "Geography", "d", "Hindi", i == 7 ? "History" : "Geography"));
        }

        assertTrue(SubjectMatchProcessor.mostOffSubject(offSubject, 100));
        DetectedQcError error = SubjectMatchProcessor.subjectMismatch(offSubject, 100, "HINDI", "Hindi");

        assertNull(error.questionId());
        assertEquals("SUBJECT_MISMATCH", error.category());
        assertEquals("Geography", error.actualValue());
        assertTrue(error.description().startsWith("93 of 100 HINDI questions look like Geography, not the assigned subject (Hindi)"),
                error.description());
        assertTrue(error.description().contains("Change subject"));
    }

    @Test
    void aFewOffSubjectQuestionsStayQuestionErrors() {
        List<DetectedQcError> offSubject = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            offSubject.add(new DetectedQcError(String.valueOf(i), UUID.randomUUID(), null, "HINDI", "OFF_SUBJECT",
                    null, null, "d", "Hindi", "Geography"));
        }
        assertFalse(SubjectMatchProcessor.mostOffSubject(offSubject, 100));
        assertFalse(SubjectMatchProcessor.mostOffSubject(offSubject.subList(0, 4), 4)); // too few to judge the paper
    }
}
