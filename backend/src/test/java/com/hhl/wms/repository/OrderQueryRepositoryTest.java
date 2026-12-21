package com.hhl.wms.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Escape từ khóa LIKE: ký tự đại diện người dùng gõ phải được tìm đúng nghĩa đen. */
class OrderQueryRepositoryTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "DH-2512 | %DH-2512%",
                "50%     | %50\\%%",
                "a_b     | %a\\_b%",
                "c:\\x   | %c:\\\\x%",
            })
    void containsEscapesWildcards(String keyword, String expected) {
        assertThat(OrderQueryRepository.contains(keyword)).isEqualTo(expected);
    }
}
