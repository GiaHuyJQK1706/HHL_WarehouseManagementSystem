package com.hhl.wms.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderHistoryWriter;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** API-06 chi tiết đơn trên PostgreSQL thật (test plan OR-02, OR-03). Rollback sau mỗi test. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class OrderDetailIT {

    private static final String CODE = "DH-991231-00001";
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2099-12-31T16:40:12+07:00");
    private static final OffsetDateTime STORED = OffsetDateTime.parse("2099-12-31T17:00:02+07:00");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderHistoryWriter historyWriter;

    private long orderId;
    private long warehouseId;

    /** Đơn mới (status 0) có 1 dòng lịch sử, như sau khi tạo đơn. */
    @BeforeEach
    void newOrder() {
        warehouseId =
                jdbc.queryForObject("SELECT id FROM warehouse WHERE code = 'K-ND'", Long.class);
        orderId =
                jdbc.queryForObject(
                        """
                        INSERT INTO orders (order_code, status,
                               supplier_name, supplier_address, supplier_phone, supplier_email,
                               supplier_lat, supplier_lon,
                               receiver_name, receiver_address, receiver_phone,
                               receiver_lat, receiver_lon, created_at, created_by)
                        VALUES (?, 0, 'NCC Ví Dụ A', 'Số 1 đường Ví Dụ', '0000000101', 'ncc-a@example.com',
                               21.046, 105.796,
                               'BNH Ví Dụ A', 'Số 2 đường Ví Dụ', '0000000201',
                               21.045, 105.792, ?, 'user01')
                        RETURNING id
                        """,
                        Long.class,
                        CODE,
                        CREATED);
        historyWriter.write(HistoryEntry.created(orderId, "user01", CREATED));
    }

    @Test
    void newOrderHasNoWarehouseAndOneHistory() throws Exception {
        detail(CODE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"))
                .andExpect(jsonPath("$.data.orderCode").value(CODE))
                .andExpect(jsonPath("$.data.createdAt").value("2099-12-31T16:40:12+07:00"))
                .andExpect(jsonPath("$.data.status").value(0))
                .andExpect(jsonPath("$.data.canConfirmDelivery").value(false))
                .andExpect(jsonPath("$.data.warehouse").value(nullValue()))
                .andExpect(jsonPath("$.data.supplier.email").value("ncc-a@example.com"))
                .andExpect(jsonPath("$.data.supplier.latitude").value(21.046))
                .andExpect(jsonPath("$.data.receiver.name").value("BNH Ví Dụ A"))
                .andExpect(jsonPath("$.data.receiver.email").value(nullValue()))
                .andExpect(jsonPath("$.data.receiver.longitude").value(105.792))
                .andExpect(jsonPath("$.data.histories.length()").value(1))
                .andExpect(jsonPath("$.data.histories[0].warehouseCode").value(nullValue()))
                .andExpect(jsonPath("$.data.histories[0].failReason").value(nullValue()));
    }

    /** OR-03: mới nhất trước; 2 dòng cùng thời điểm thì dòng ghi sau đứng trước. */
    @Test
    void or03_historiesNewestFirstWithFailReason() throws Exception {
        moveTo(3, 2);
        OffsetDateTime failedAgain = STORED.plusHours(17);
        historyWriter.writeAll(
                List.of(
                        HistoryEntry.stored(orderId, warehouseId, HistoryEntry.SYSTEM, STORED),
                        HistoryEntry.failed(orderId, warehouseId, "LD2", "user01", STORED),
                        HistoryEntry.failed(orderId, warehouseId, "LD1", "user02", failedAgain)));

        detail(CODE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.statusName").value("Giao thất bại"))
                .andExpect(jsonPath("$.data.failCount").value(2))
                .andExpect(jsonPath("$.data.warehouse.code").value("K-ND"))
                .andExpect(jsonPath("$.data.warehouse.name").value("Kho Nghĩa Đô"))
                .andExpect(jsonPath("$.data.warehouse.address").isNotEmpty())
                .andExpect(jsonPath("$.data.histories[*].status").value(contains(3, 3, 1, 0)))
                .andExpect(
                        jsonPath("$.data.histories[*].performedBy")
                                .value(contains("user02", "user01", "system", "user01")))
                .andExpect(jsonPath("$.data.histories[0].warehouseCode").value("K-ND"))
                .andExpect(jsonPath("$.data.histories[0].failReason.code").value("LD1"))
                .andExpect(
                        jsonPath("$.data.histories[0].failReason.description")
                                .value("Khách hàng vắng, hẹn giao sau"))
                .andExpect(jsonPath("$.data.histories[1].failReason.code").value("LD2"));
    }

    /** NV-04: chỉ trạng thái 1 và 3 được xác nhận giao. */
    @ParameterizedTest
    @CsvSource({"1, 0, true", "2, 0, false", "3, 1, true", "4, 3, false"})
    void canConfirmDeliveryOnlyWhenStoredOrFailed(int status, int failCount, boolean expected)
            throws Exception {
        moveTo(status, failCount);
        detail(CODE).andExpect(jsonPath("$.data.canConfirmDelivery").value(expected));
    }

    /** OR-02 + mã sai định dạng. */
    @ParameterizedTest
    @ValueSource(strings = {"DH-991231-99999", "DH-1", "abc", "dh-991231-00001"})
    void or02_unknownOrMalformedCodeIs404(String code) throws Exception {
        detail(code)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SYSS-1100"))
                .andExpect(jsonPath("$.message").value("Đơn hàng không tồn tại trong hệ thống"));
    }

    @Test
    void requiresToken() throws Exception {
        mvc.perform(get("/api/orders/{code}", CODE)).andExpect(status().isUnauthorized());
    }

    private ResultActions detail(String code) throws Exception {
        return mvc.perform(get("/api/orders/{code}", code).with(user("user01")));
    }

    private void moveTo(int status, int failCount) {
        jdbc.update(
                """
                UPDATE orders SET status = ?, warehouse_id = ?, stored_at = ?, fail_count = ?
                 WHERE id = ?
                """,
                status,
                warehouseId,
                STORED,
                failCount,
                orderId);
    }
}
