package com.qpaperqc.backend.application.jumbling;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JumblingLastPageTest {

    @Test
    void aLastPageAtLeastTheSetPercentOfTheLeastFilledOtherPageMayMove() {
        // Other pages 540–570 pt; the last 500 pt is 93% of 540.
        JumblingContextResolver.LastPage last = JumblingContextResolver.lastPage(List.of(570.0, 540.0, 560.0, 500.0), 4, 90);
        assertThat(last.movable()).isTrue();
        assertThat(last.note()).contains("93% as full").contains("can be part of the page rule");
    }

    @Test
    void aShortLastPageStaysLast() {
        JumblingContextResolver.LastPage last = JumblingContextResolver.lastPage(List.of(570.0, 540.0, 560.0, 220.0), 4, 90);
        assertThat(last.movable()).isFalse();
        assertThat(last.note()).contains("41% as full").contains("stays last");
    }

    @Test
    void unknownHeightsKeepTheLastPageLast() {
        JumblingContextResolver.LastPage last = JumblingContextResolver.lastPage(null, 4, 90);
        assertThat(last.movable()).isFalse();
        assertThat(last.note()).contains("stays last");
    }
}
