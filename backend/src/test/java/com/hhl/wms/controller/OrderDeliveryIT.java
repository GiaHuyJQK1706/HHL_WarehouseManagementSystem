package com.hhl.wms.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.security.CurrentUser;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * API-07 trên PostgreSQL thật: HTTP status, mã lỗi, dữ liệu ghi xuống DB (test plan DL-01 → DL-09).
 * Rollback sau mỗi test; phần chạy đồng thời ở {@code DeliveryConcurrencyIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class OrderDeliveryIT {

    private static final String CODE = "DH-991231-00001";
    private static final String SUCCESS = "{\"result\":\"SUCCESS\"}";
    private static final String FAILED = "{\"result\":\"FAILED\",\"failReasonCode\":\"LD2\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private int available;

    /** Đơn Lưu kho ở K-ND, chiếm 1 chỗ. */
    @BeforeEach
    void storedOrder() {
        jdbc.update("UPDATE warehouse SET available = available - 1 WHERE code = 'K-ND'");
        available = available();
        jdbc.update(
                """
                INSERT INTO orders (order_code, status, warehouse_id, stored_at,
                       supplier_name, supplier_address, supplier_phone, supplier_lat, supplier_lon,
                       receiver_name, receiver_address, receiver_phone, receiver_lat, receiver_lon,
                       created_at, created_by)
                SELECT ?, 1, id, now(), 'NCC Ví Dụ A', 'Số 1 đường Ví Dụ', '0000000101', 21, 105.7,
                       'BNH Ví Dụ A', 'Số 2 đường Ví Dụ', '0000000201', 21, 105.7, now(), 'user01'
                  FROM warehouse WHERE code = 'K-ND'
                """,
                CODE);
    }

    /** DL-01, DL-02. */
    @ParameterizedTest
    @CsvSource({"1, 0", "3, 2"})
    void successFreesOneSlotAndWritesHistory(int from, int failCount) throws Exception {
        moveTo(from, failCount);

        confirm(CODE, SUCCESS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"))
                .andExpect(jsonPath("$.data.orderCode").value(CODE))
                .andExpect(jsonPath("$.data.status").value(2))
                .andExpect(jsonPath("$.data.statusName").value("Giao thành công"))
                .andExpect(jsonPath("$.data.deliveredAt").value(matchesPattern(".*\\+07:00$")))
                .andExpect(jsonPath("$.data.failCount").value(failCount));

        assertThat(available()).isEqualTo(available + 1);
        assertHistoryMatchesOrder(2, null);
    }

    /** DL-03, DL-04. */
    @ParameterizedTest
    @CsvSource({"1, 0", "3, 1"})
    void failureCountsUpAndKeepsTheSlot(int from, int failCount) throws Exception {
        moveTo(from, failCount);

        confirm(CODE, FAILED)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(3))
                .andExpect(jsonPath("$.data.statusName").value("Giao thất bại"))
                .andExpect(jsonPath("$.data.failCount").value(failCount + 1));

        assertThat(available()).isEqualTo(available);
        assertHistoryMatchesOrder(3, "LD2");
    }

    /** Q-12: đã thất bại 3 lần mà BATCH-02 chưa chạy thì vẫn được xác nhận tiếp. */
    @Test
    void orderWithThreeFailuresCanStillBeDelivered() throws Exception {
        moveTo(3, 3);
        confirm(CODE, SUCCESS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(2))
                .andExpect(jsonPath("$.data.failCount").value(3));
    }

    /** SCR-04 tải lại sau khi xác nhận: trạng thái mới, dòng lịch sử mới có lý do, nút bị khóa. */
    @Test
    void detailShowsTheNewResult() throws Exception {
        confirm(CODE, FAILED).andExpect(status().isOk());
        detail().andExpect(jsonPath("$.data.status").value(3))
                .andExpect(jsonPath("$.data.canConfirmDelivery").value(true))
                .andExpect(jsonPath("$.data.histories[0].failReason.code").value("LD2"))
                .andExpect(jsonPath("$.data.histories[0].performedBy").value("user02"));

        confirm(CODE, SUCCESS).andExpect(status().isOk());
        detail().andExpect(jsonPath("$.data.status").value(2))
                .andExpect(jsonPath("$.data.canConfirmDelivery").value(false))
                .andExpect(jsonPath("$.data.histories.length()").value(2));
    }

    /** DL-05, DL-06, DL-07: không ghi gì. */
    @ParameterizedTest
    @ValueSource(ints = {0, 2, 4})
    void otherStatusesAreRejected(int status) throws Exception {
        moveTo(status, 0);
        for (String body : new String[] {SUCCESS, FAILED}) {
            confirm(CODE, body)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SYSS-1101"))
                    .andExpect(jsonPath("$.message").value("Đơn hàng không ở trạng thái xác nhận"));
        }
        assertNothingChanged(status);
    }

    /** DL-08 + mã sai định dạng. */
    @ParameterizedTest
    @ValueSource(strings = {"DH-991231-99999", "DH-1", "dh-991231-00001"})
    void unknownOrder(String code) throws Exception {
        confirm(code, SUCCESS)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SYSS-1100"));
    }

    /** DL-09 và các input sai khác: 400 SYSS-0002, lỗi nằm đúng field, không ghi gì. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    {}                                              | result         | SYSS-0011
                    {"result":""}                                   | result         | SYSS-0011
                    {"result":"  "}                                 | result         | SYSS-0011
                    {"result":"success"}                            | result         | SYSS-0005
                    {"result":0}                                    | result         | SYSS-0005
                    {"result":"FAILED"}                             | failReasonCode | SYSS-0011
                    {"result":"FAILED","failReasonCode":" "}        | failReasonCode | SYSS-0011
                    {"result":"FAILED","failReasonCode":"LD9"}      | failReasonCode | SYSS-0005
                    {"result":"FAILED","failReasonCode":"ld1"}      | failReasonCode | SYSS-0005
                    """)
    void invalidInput(String body, String field, String code) throws Exception {
        confirm(CODE, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").value(code));
        assertNothingChanged(1);
    }

    @Test
    void requiresToken() throws Exception {
        mvc.perform(
                        post("/api/orders/{code}/delivery", CODE)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(SUCCESS))
                .andExpect(status().isUnauthorized());
        assertNothingChanged(1);
    }

    private ResultActions confirm(String code, String body) throws Exception {
        CurrentUser user = new CurrentUser(2, "user02", "K-MD");
        return mvc.perform(
                post("/api/orders/{code}/delivery", code)
                        .with(authentication(new TestingAuthenticationToken(user, null, "USER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private ResultActions detail() throws Exception {
        CurrentUser user = new CurrentUser(2, "user02", "K-MD");
        return mvc.perform(
                get("/api/orders/{code}", CODE)
                        .with(authentication(new TestingAuthenticationToken(user, null, "USER"))));
    }

    private void moveTo(int status, int failCount) {
        jdbc.update(
                "UPDATE orders SET status = ?, fail_count = ? WHERE order_code = ?",
                status,
                failCount,
                CODE);
    }

    private int available() {
        return jdbc.queryForObject(
                "SELECT available FROM warehouse WHERE code = 'K-ND'", Integer.class);
    }

    /** Đúng 1 dòng lịch sử, cùng trạng thái, kho và thời điểm với đơn. */
    private void assertHistoryMatchesOrder(int status, String reason) {
        Map<String, Object> row =
                jdbc.queryForMap(
                        """
                        SELECT o.status, h.status AS h_status, h.fail_reason_code, h.performed_by,
                               h.warehouse_id = o.warehouse_id
                                 AND h.performed_at = o.delivered_at
                                 AND o.updated_at = o.delivered_at AS same
                          FROM orders o JOIN order_history h ON h.order_id = o.id
                         WHERE o.order_code = ?
                        """,
                        CODE);
        assertThat(row)
                .containsEntry("status", status)
                .containsEntry("h_status", status)
                .containsEntry("fail_reason_code", reason)
                .containsEntry("performed_by", "user02")
                .containsEntry("same", true);
    }

    private void assertNothingChanged(int status) {
        assertThat(
                        jdbc.queryForMap(
                                "SELECT status, fail_count, delivered_at FROM orders WHERE"
                                        + " order_code = ?",
                                CODE))
                .containsEntry("status", status)
                .containsEntry("fail_count", 0)
                .containsEntry("delivered_at", null);
        assertThat(
                        jdbc.queryForObject(
                                """
                                SELECT count(*) FROM order_history h JOIN orders o ON o.id = h.order_id
                                 WHERE o.order_code = ?
                                """,
                                Integer.class,
                                CODE))
                .isZero();
        assertThat(available()).isEqualTo(available);
    }
}
