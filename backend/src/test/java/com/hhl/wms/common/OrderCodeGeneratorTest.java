package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Test plan CM-01, CM-02 + ánh xạ lỗi vượt 99.999 đơn/ngày. Đồng thời thật ở OrderCodeGeneratorIT.
 */
class OrderCodeGeneratorTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 7);

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final OrderCodeGenerator generator = new OrderCodeGenerator(jdbc);

    @Test
    void cm01_formatsDateAndZeroPaddedSequence() {
        assertThat(OrderCodeGenerator.format(DAY, 1)).isEqualTo("DH-261207-00001");
        assertThat(OrderCodeGenerator.format(DAY, 99_999)).isEqualTo("DH-261207-99999");
    }

    @Test
    void cm02_sequence100000IsLimitExceeded() {
        assertThatThrownBy(() -> OrderCodeGenerator.format(DAY, 100_000))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> {
                            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SYSS_0010);
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                            assertThat(ex.getMessage())
                                    .isEqualTo("Giá trị vượt quá quy định 99999 đơn hàng/ngày");
                        });
        assertThatThrownBy(() -> OrderCodeGenerator.format(DAY, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nextBlockReturnsContiguousCodesEndingAtReturnedValue() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(DAY), eq(3))).thenReturn(12);

        assertThat(generator.next(DAY, 3))
                .containsExactly("DH-261207-00010", "DH-261207-00011", "DH-261207-00012");
    }

    @Test
    void checkViolationBecomesLimitExceeded() {
        var dbError =
                new DataIntegrityViolationException(
                        "ck_order_seq_range", new SQLException("violates check", "23514"));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any())).thenThrow(dbError);

        assertThatThrownBy(() -> generator.next(DAY))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> {
                            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SYSS_0010);
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                            assertThat(ex.getMessage())
                                    .isEqualTo("Giá trị vượt quá quy định 99999 đơn hàng/ngày");
                        });
    }

    @Test
    void otherIntegrityErrorsAreNotHidden() {
        var dbError = new DataIntegrityViolationException("x", new SQLException("unique", "23505"));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any())).thenThrow(dbError);

        assertThatThrownBy(() -> generator.next(DAY)).isSameAs(dbError);
    }

    @Test
    void blockLargerThanDailyLimitIsRejectedBeforeQuery() {
        assertThatThrownBy(() -> generator.next(DAY, 100_000))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void validatesOrderCodeFormat() {
        assertThat(OrderCodeGenerator.isValid("DH-261207-00001")).isTrue();
        assertThat(OrderCodeGenerator.isValid("DH-261207-0001")).isFalse();
        assertThat(OrderCodeGenerator.isValid("dh-261207-00001")).isFalse();
        assertThat(OrderCodeGenerator.isValid(null)).isFalse();
    }
}
