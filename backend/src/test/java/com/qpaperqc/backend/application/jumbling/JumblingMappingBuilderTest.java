package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.web.dto.QuestionMapping;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link JumblingContextResolver.Context} is a plain record — constructible directly here without
 * any DB/Spring context, matching this suite's "pure function" testing convention. */
class JumblingMappingBuilderTest {

    private static final List<List<String>> QUESTION_SLICES = List.of(List.of("05", "06"));
    private static final Map<String, List<String>> OPTION_LABELS = Map.of(
            "05", List.of("A", "B", "C", "D"),
            "06", List.of("A", "B", "C", "D"));

    private static JumblingContextResolver.Context context() {
        return new JumblingContextResolver.Context(4, 1, QUESTION_SLICES, OPTION_LABELS, 2);
    }

    @Test
    void nullOptionOrder_keepsOptionsIdentityMapped() {
        List<QuestionMapping> mapping = JumblingMappingBuilder.build(List.of("05", "06"), List.of(1), context(), null);

        assertEquals(2, mapping.size());
        for (QuestionMapping q : mapping) {
            for (QuestionMapping.OptionMapping option : q.options()) {
                assertEquals(option.optionNumberInCopy(), option.optionInMaster(),
                        "Logic 1/2 must keep Option Number in Copy == Option In Master");
            }
        }
        assertEquals("01", mapping.get(0).newQuestionNumber());
        assertEquals("02", mapping.get(1).newQuestionNumber());
    }

    @Test
    void realOptionOrder_reflectsTheReorderedLetters() {
        Map<String, List<String>> optionOrderByQuestionNumber = Map.of(
                "05", List.of("B", "C", "A", "D"),
                "06", List.of("D", "A", "B", "C"));

        List<QuestionMapping> mapping = JumblingMappingBuilder.build(
                List.of("05", "06"), List.of(1), context(), optionOrderByQuestionNumber);

        QuestionMapping q05 = mapping.get(0);
        assertEquals(List.of(
                new QuestionMapping.OptionMapping("A", "B"),
                new QuestionMapping.OptionMapping("B", "C"),
                new QuestionMapping.OptionMapping("C", "A"),
                new QuestionMapping.OptionMapping("D", "D")
        ), q05.options());

        QuestionMapping q06 = mapping.get(1);
        assertEquals(List.of(
                new QuestionMapping.OptionMapping("A", "D"),
                new QuestionMapping.OptionMapping("B", "A"),
                new QuestionMapping.OptionMapping("C", "B"),
                new QuestionMapping.OptionMapping("D", "C")
        ), q06.options());
    }

    @Test
    void pageNumbers_areDerivedForEveryQuestion() {
        List<QuestionMapping> mapping = JumblingMappingBuilder.build(List.of("05", "06"), List.of(1), context(), null);
        for (QuestionMapping q : mapping) {
            assertEquals(1, q.pageNumberInMaster());
            assertEquals(1, q.pageNumberInCopy());
        }
    }
}
