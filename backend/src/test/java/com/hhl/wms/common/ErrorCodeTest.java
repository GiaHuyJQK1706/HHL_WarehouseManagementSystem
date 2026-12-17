package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ErrorCodeTest {

    @Test
    void limitMessageIncludesParameter() {
        assertThat(ErrorCode.SYSS_0010.format("15 ngày"))
                .isEqualTo("Giá trị vượt quá quy định 15 ngày");
    }

    @Test
    void fromCodeFindsEnumByString() {
        assertThat(ErrorCode.fromCode("SYSS-1101")).contains(ErrorCode.SYSS_1101);
        assertThat(ErrorCode.fromCode("SYSS-9999")).isEmpty();
    }
}
