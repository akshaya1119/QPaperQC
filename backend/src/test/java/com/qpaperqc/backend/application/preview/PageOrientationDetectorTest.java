package com.qpaperqc.backend.application.preview;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class PageOrientationDetectorTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsEachPageTurnAndLeavesUnsureOrMissingPagesEmpty() {
        var response = mapper.readTree("""
                {"pages": [
                  {"page": 11, "turn": "0"},
                  {"page": 12, "turn": "90"},
                  {"page": 13, "turn": "UNSURE"},
                  {"page": 15, "turn": "270"},
                  {"page": 40, "turn": "180"}
                ]}""");

        Integer[] turns = PageOrientationDetector.parse(response, 10, 15);

        assertThat(turns).containsExactly(0, 90, null, null, 270);
    }
}
