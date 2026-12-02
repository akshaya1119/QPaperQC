package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IdmlStemNumberTest {

    @Test
    void numberAndTabInOneRun() {
        String xml = "<CharacterStyleRange><Content>25.\tWhat is it?</Content></CharacterStyleRange>";
        assertEquals("25", IdmlStemNumber.find(xml));
        assertEquals("<CharacterStyleRange><Content>3.\tWhat is it?</Content></CharacterStyleRange>",
                IdmlStemNumber.replace(xml, "3"));
    }

    @Test
    void numberInItsOwnRunAndTabInTheNext() {
        // Q27 of a real reviewer file: the typesetter's edit left "27." alone in a run.
        String xml = "<CharacterStyleRange><Content>27.</Content></CharacterStyleRange>"
                + "<CharacterStyleRange FontStyle=\"Bold\"><Content> \tGenerating many ideas is called?</Content></CharacterStyleRange>";
        assertEquals("27", IdmlStemNumber.find(xml));
        assertEquals("<CharacterStyleRange><Content>5.</Content></CharacterStyleRange>"
                        + "<CharacterStyleRange FontStyle=\"Bold\"><Content>\tGenerating many ideas is called?</Content></CharacterStyleRange>",
                IdmlStemNumber.replace(xml, "5"));
    }

    @Test
    void numberSplitAcrossRunsIncludingTheTabRun() {
        String xml = "<Content>2</Content><Content>7.\tText</Content>";
        assertEquals("27", IdmlStemNumber.find(xml));
        assertEquals("<Content>5.</Content><Content>\tText</Content>", IdmlStemNumber.replace(xml, "5"));
    }

    @Test
    void optionsAreNeverTakenForANumber() {
        String options = "<Content>(A)\tBoth (A) </Content><Content>&amp; (B)</Content><Br />"
                + "<Content>(B)\tNone</Content><Br /><Content>(C)\tAll</Content>";
        assertNull(IdmlStemNumber.find(options));
        assertEquals(options, IdmlStemNumber.replace(options, "9"));
        // Text without digits before a tab in a later run is not a number either.
        assertNull(IdmlStemNumber.find("<Content>(A)\tx </Content><Content>& (B)</Content><Content>(B)\ty</Content>"));
    }

    @Test
    void aLineBreakStartsAfresh() {
        assertEquals("4", IdmlStemNumber.find("<Content>12</Content><Br /><Content>4.\tText</Content>"));
    }
}
