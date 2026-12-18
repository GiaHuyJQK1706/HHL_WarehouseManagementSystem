package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PageResponseTest {

    @Test
    void totalPagesRoundsUp() {
        assertThat(PageResponse.of(List.of(), 1, 10, 0).totalPages()).isZero();
        assertThat(PageResponse.of(List.of(), 1, 10, 10).totalPages()).isEqualTo(1);
        assertThat(PageResponse.of(List.of(), 2, 10, 11).totalPages()).isEqualTo(2);
    }
}
