package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.web.dto.JumblingCopyResponse;
import com.qpaperqc.backend.web.dto.JumblingResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PageQuestionAndOptionReorderJumblingServiceTest {

    private static final List<String> ABCD = List.of("A", "B", "C", "D");

    @Test
    void aQuestionWithAPinnedOptionKeepsItsOptionsWhileTheOthersAreReordered() {
        // Q2 has "All of the above" (a Pinned Option Master phrase) among its options.
        JumblingContextResolver.Context ctx = new JumblingContextResolver.Context(4, 1,
                List.of(List.of("1", "2", "3", "4")),
                Map.of("1", ABCD, "2", ABCD, "3", ABCD, "4", ABCD), 1, Set.of("2"));
        JumblingContextResolver resolver = mock(JumblingContextResolver.class);
        when(resolver.resolveForGenerate("PM-1")).thenReturn(ctx);
        PageQuestionAndOptionReorderJumblingService service =
                new PageQuestionAndOptionReorderJumblingService(resolver, mock(JumblingRunRepository.class));

        JumblingResponse response = service.generate("PM-1", List.of(1), List.of(1), List.of("B", "C"), 1, "tester");

        assertThat(response.optionsKeptInPlace()).containsExactly("2");
        JumblingCopyResponse copy = response.copies().get(0);
        assertThat(optionsInMaster(copy, "2")).containsExactly("A", "B", "C", "D");
        assertThat(optionsInMaster(copy, "1")).containsExactly("B", "C", "A", "D");
    }

    @Test
    void pinnedWordingMatchesIgnoringCaseSpacesAndAClosingStop() {
        assertThat(JumblingContextResolver.normalizeOption(" All  of the Above. "))
                .isEqualTo(JumblingContextResolver.normalizeOption("All of the above"));
        assertThat(JumblingContextResolver.normalizeOption("इनमें से कोई नहीं।"))
                .isEqualTo(JumblingContextResolver.normalizeOption("इनमें से कोई नहीं"));
        assertThat(JumblingContextResolver.normalizeOption("All of the above are wrong"))
                .isNotEqualTo(JumblingContextResolver.normalizeOption("All of the above"));
    }

    /** The master option shown at each new position (A, B, C, D) of {@code questionNumber} in the copy. */
    private static List<String> optionsInMaster(JumblingCopyResponse copy, String questionNumber) {
        return copy.questionMapping().stream()
                .filter(q -> q.originalQuestionNumber().equals(questionNumber))
                .findFirst().orElseThrow()
                .options().stream()
                .sorted(java.util.Comparator.comparing(o -> o.optionNumberInCopy()))
                .map(o -> o.optionInMaster())
                .toList();
    }
}
