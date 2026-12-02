package com.qpaperqc.backend.application.extraction;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class QuestionGroupStitcherTest {

    private static QuestionRow q(String number, String ref) {
        return new QuestionRow(number, "HINDI", "Question " + number, List.of("a", "b", "c", "d"), List.of(),
                null, 1, null, null, ref, null, null);
    }

    private static QuestionGroupRow passage(String ref) {
        return new QuestionGroupRow(ref, "PASSAGE", "HINDI", "Read the poem", "line 1\nline 2", 1, null);
    }

    private static List<String> refs(QuestionGroupStitcher.Part part) {
        return part.rows().stream().map(QuestionRow::groupRef).toList();
    }

    @Test
    void keepsGroupWhollyInsideOnePart() {
        QuestionGroupStitcher.Part part = new QuestionGroupStitcher.Part(
                List.of(q("40", null), q("41", "c1:G1"), q("42", "c1:G1"), q("43", null)), List.of(passage("c1:G1")));

        QuestionGroupStitcher.Part result = QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(List.of(part)));

        assertEquals(Arrays.asList(null, "c1:G1", "c1:G1", null), refs(result));
        assertEquals(1, result.groups().size());
    }

    @Test
    void linksContinuedQuestionsToPassageAtEndOfPreviousPart() {
        QuestionGroupStitcher.Part first = new QuestionGroupStitcher.Part(
                List.of(q("39", null), q("40", null)), List.of(passage("c1:G1")));
        QuestionGroupStitcher.Part second = new QuestionGroupStitcher.Part(
                List.of(q("41", QuestionGroupStitcher.CONTINUED), q("42", QuestionGroupStitcher.CONTINUED), q("43", null)),
                List.of());

        QuestionGroupStitcher.Part result = QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(List.of(first, second)));

        assertEquals(Arrays.asList(null, null, "c1:G1", "c1:G1", null), refs(result));
    }

    @Test
    void treatsUnknownRefLikeContinued() {
        QuestionGroupStitcher.Part first = new QuestionGroupStitcher.Part(List.of(q("40", null)), List.of(passage("c1:G1")));
        // Gemini forgot the CONTINUED convention and invented its own ref with no group behind it.
        QuestionGroupStitcher.Part second = new QuestionGroupStitcher.Part(
                List.of(q("41", "c2:G1"), q("42", "c2:G1")), List.of());

        QuestionGroupStitcher.Part result = QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(List.of(first, second)));

        assertEquals(Arrays.asList(null, "c1:G1", "c1:G1"), refs(result));
    }

    @Test
    void continuedWithNothingOpenIsClearedAtTheEnd() {
        QuestionGroupStitcher.Part only = new QuestionGroupStitcher.Part(
                List.of(q("1", QuestionGroupStitcher.CONTINUED), q("2", null)), List.of());

        QuestionGroupStitcher.Part stitched = QuestionGroupStitcher.stitch(List.of(only));
        assertEquals(QuestionGroupStitcher.CONTINUED, stitched.rows().get(0).groupRef()); // left for an outer join

        QuestionGroupStitcher.Part result = QuestionGroupStitcher.finish(stitched);
        assertNull(result.rows().get(0).groupRef());
    }

    @Test
    void groupClosesOnceItsQuestionsAreFollowedByAStandaloneQuestion() {
        QuestionGroupStitcher.Part first = new QuestionGroupStitcher.Part(List.of(q("40", null)), List.of(passage("c1:G1")));
        QuestionGroupStitcher.Part second = new QuestionGroupStitcher.Part(
                List.of(q("41", QuestionGroupStitcher.CONTINUED), q("42", null)), List.of());
        // A later CONTINUED must not re-attach to the already-closed G1.
        QuestionGroupStitcher.Part third = new QuestionGroupStitcher.Part(
                List.of(q("43", QuestionGroupStitcher.CONTINUED)), List.of());

        QuestionGroupStitcher.Part result =
                QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(List.of(first, second, third)));

        assertEquals(Arrays.asList(null, "c1:G1", null, null), refs(result));
    }

    @Test
    void groupStaysOpenAcrossAPartWhoseQuestionsAllContinueIt() {
        QuestionGroupStitcher.Part first = new QuestionGroupStitcher.Part(List.of(q("40", null)), List.of(passage("c1:G1")));
        QuestionGroupStitcher.Part second = new QuestionGroupStitcher.Part(
                List.of(q("41", QuestionGroupStitcher.CONTINUED)), List.of());
        QuestionGroupStitcher.Part third = new QuestionGroupStitcher.Part(
                List.of(q("42", QuestionGroupStitcher.CONTINUED), q("43", null)), List.of());

        QuestionGroupStitcher.Part result =
                QuestionGroupStitcher.finish(QuestionGroupStitcher.stitch(List.of(first, second, third)));

        assertEquals(Arrays.asList(null, "c1:G1", "c1:G1", null), refs(result));
    }
}
