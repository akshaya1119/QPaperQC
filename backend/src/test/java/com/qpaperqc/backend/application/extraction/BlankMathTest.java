package com.qpaperqc.backend.application.extraction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlankMathTest {
    @Test
    void blanksWrappedInMathBecomePlainUnderscores() {
        assertEquals("______ word in the above passage", LatexAutoDelimiter.stripSpuriousBlankMath("$______$ word in the above passage"));
        assertEquals("___ word", LatexAutoDelimiter.stripSpuriousBlankMath("$\\_\\_\\_$ word"));
        assertEquals("$x_1$ stays", LatexAutoDelimiter.stripSpuriousBlankMath("$x_1$ stays"));
    }
}
