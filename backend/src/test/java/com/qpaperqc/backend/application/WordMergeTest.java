package com.qpaperqc.backend.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WordMergeTest {

    private static final String DETECTED = "School management demand a primary teached to be effective";

    /** 3116 Q05: the first correction ("demands") is in; the second ("teacher") must keep it. */
    @Test
    void secondCorrectionKeepsTheFirst() {
        assertEquals("School management demands a primary teacher to be effective",
                WordMerge.apply(DETECTED, "School management demand a primary teacher to be effective",
                        "School management demands a primary teached to be effective"));
        // The other way round too.
        assertEquals("School management demands a primary teacher to be effective",
                WordMerge.apply(DETECTED, "School management demands a primary teached to be effective",
                        "School management demand a primary teacher to be effective"));
    }

    @Test
    void aChangeAlreadyMadeIsLeftAlone() {
        String current = "School management demands a primary teacher to be effective";
        assertEquals(current, WordMerge.apply(DETECTED, "School management demand a primary teacher to be effective", current));
    }

    @Test
    void insertionsDeletionsAndHindi() {
        assertEquals("All of the above options", WordMerge.apply("All the above", "All of the above", "All the above options"));
        assertEquals("Recording of data", WordMerge.apply("Recording to the data", "Recording of data", "Recording to the data"));
        assertEquals("निम्नलिखित में से कौन उदाहरण नहीं है?",
                WordMerge.apply("अम्रलिखित में से कौन उदाहरण नहीं है?", "निम्नलिखित में से कौन उदाहरण नहीं है?",
                        "अम्रलिखित में से कौन उदाहरण नहीं है?"));
    }

    @Test
    void nothingIsChangedWhenAWordCannotBePlacedExactly() {
        // "is" occurs twice and its neighbours were rewritten — it can't be placed safely.
        assertNull(WordMerge.apply("It is what it is", "It was what it is", "Something else entirely"));
        // The changed word and its neighbours occur twice in the current text — which one is meant?
        assertNull(WordMerge.apply("a b", "a c", "a b x a b"));
    }
}
