package com.qpaperqc.backend.application.extraction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class QuestionNumberTextTest {

    @Test
    void stripsTheFullStopOrCommaAroundTheNumber() {
        assertEquals("1", QuestionNumberText.clean("1."));
        assertEquals("3", QuestionNumberText.clean("3,"));
        assertEquals("12", QuestionNumberText.clean(" 12 . "));
        assertEquals("4", QuestionNumberText.clean(".4"));
        assertEquals("७", QuestionNumberText.clean("७."));
    }

    @Test
    void keepsPunctuationInsideASectionLabel() {
        assertEquals("प्र.१ अ) 2", QuestionNumberText.clean("प्र.१ अ) 2."));
        assertEquals("15", QuestionNumberText.clean("15"));
    }

    @Test
    void neverBlanksANumber() {
        assertEquals(".", QuestionNumberText.clean("."));
        assertNull(QuestionNumberText.clean(null));
    }
}
