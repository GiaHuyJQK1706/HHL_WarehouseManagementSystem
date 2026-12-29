package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.TestcontainersConfiguration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** Ghi {@code order_history} trên PostgreSQL thật. Mỗi test rollback nên không để lại dữ liệu. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OrderHistoryWriterIT {

    private static final OffsetDateTime AT = OffsetDateTime.parse("2099-01-15T14:30:05+07:00");

    @Autowired OrderHistoryWriter writer;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    @Test
    void writesEveryStatusChangeWithReasonAndTime() {
        tx.executeWithoutResult(s -> {
            long orderId = insertOrder("DH-990115-00001");
            long whId = jdbc.queryForObject("SELECT min(id) FROM warehouse", Long.class);

            writer.write(HistoryEntry.created(orderId, "admin", AT));
            writer.writeAll(
                    List.of(
                            HistoryEntry.stored(
                                    orderId, whId, HistoryEntry.SYSTEM, AT.plusHours(1)),
                            HistoryEntry.failed(orderId, whId, "LD2", "admin", AT.plusHours(2))));

            List<Map<String, Object>> rows =
                    jdbc.queryForList(
                            """
                            SELECT status, warehouse_id, fail_reason_code, performed_by,
                                   performed_at
                              FROM order_history WHERE order_id = ? ORDER BY id
                            """,
                            orderId);
            assertThat(rows)
                    .extracting(r -> ((Number) r.get("status")).intValue())
                    .containsExactly(0, 1, 3);
            assertThat(rows.get(0).get("warehouse_id")).isNull();
            assertThat(rows.get(2).get("fail_reason_code")).isEqualTo("LD2");
            assertThat(rows.get(1).get("performed_by")).isEqualTo("system");
            // TIMESTAMPTZ giữ đúng thời điểm, không lệch múi giờ.
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT min(performed_at) = ?::timestamptz FROM"
                                            + " order_history WHERE order_id = ?",
                                    Boolean.class,
                                    AT.toString(),
                                    orderId))
                    .isTrue();
            s.setRollbackOnly();
        });
    }

    @Test
    void writeCreatedCopiesCreatorAndTimeFromOrders() {
        tx.executeWithoutResult(s -> {
            insertOrder("DH-990115-00002");
            insertOrder("DH-990115-00003");

            int written =
                    writer.writeCreated(List.of("DH-990115-00002", "DH-990115-00003", "DH-x"));

            assertThat(written).isEqualTo(2);
            assertThat(
                            jdbc.queryForObject(
                                    """
                                    SELECT count(*) FROM order_history h
                                      JOIN orders o ON o.id = h.order_id
                                     WHERE o.order_code LIKE 'DH-990115-%'
                                       AND h.status = 0 AND h.performed_by = o.created_by
                                       AND h.performed_at = o.created_at
                                    """,
                                    Integer.class))
                    .isEqualTo(2);
            s.setRollbackOnly();
        });
    }

    @Test
    void refusesToRunOutsideTransaction() {
        assertThatThrownBy(() -> writer.write(HistoryEntry.created(1, "admin", AT)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private long insertOrder(String code) {
        return jdbc.queryForObject(
                """
                INSERT INTO orders (order_code, supplier_name, supplier_address, supplier_phone,
                                    supplier_lat, supplier_lon, receiver_name, receiver_address,
                                    receiver_phone, receiver_lat, receiver_lon, created_at, created_by)
                VALUES (?, 'NCC', 'Đường Ví Dụ', '0000000103', 21.0, 105.8,
                        'BNH', 'Đường Ví Dụ', '0000000203', 21.0, 105.8, ?::timestamptz, 'admin')
                RETURNING id
                """,
                Long.class,
                code,
                AT.toString());
    }
}
