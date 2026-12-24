package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Dữ liệu và câu kiểm dùng chung cho IT điều phối. Các IT này cần nhiều transaction thật nên không
 * dùng {@code @Transactional} để rollback, mà dọn bảng bằng {@link #reset()}.
 */
class DispatchTestData {

    /** Thời điểm tạo của đơn đầu tiên; phải ở quá khứ thì mới được điều phối. */
    static final OffsetDateTime FIRST_CREATED = OffsetDateTime.parse("2026-01-05T08:00:00+07:00");

    private final JdbcTemplate jdbc;

    DispatchTestData(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void reset() {
        jdbc.update("DELETE FROM order_history");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM batch_log");
        jdbc.update("UPDATE warehouse SET available = capacity");
    }

    /** Đơn mới số {@code n} có BNH ở đúng tọa độ kho {@code whCode}; n lớn hơn thì tạo sau. */
    long newOrderAt(String whCode, int n) {
        return newOrderAt(whCode, n, FIRST_CREATED.plusSeconds(n));
    }

    long newOrderAt(String whCode, int n, OffsetDateTime createdAt) {
        return jdbc.queryForObject(
                """
                INSERT INTO orders (order_code, supplier_name, supplier_address, supplier_phone,
                       supplier_lat, supplier_lon, receiver_name, receiver_address, receiver_phone,
                       receiver_lat, receiver_lon, created_at, created_by)
                SELECT ?, 'NCC', 'Hà Nội', '0912345678', 21.0, 105.8,
                       'BNH', 'Hà Nội', '0987654321', latitude, longitude, ?, 'it'
                  FROM warehouse WHERE code = ?
                RETURNING id
                """,
                Long.class,
                code(n),
                createdAt,
                whCode);
    }

    static String code(int n) {
        return "DH-260105-%05d".formatted(n);
    }

    long warehouseId(String code) {
        return jdbc.queryForObject("SELECT id FROM warehouse WHERE code = ?", Long.class, code);
    }

    int available(String whCode) {
        return jdbc.queryForObject(
                "SELECT available FROM warehouse WHERE code = ?", Integer.class, whCode);
    }

    void fillAll() {
        jdbc.update("UPDATE warehouse SET available = 0");
    }

    int countByStatus(int status) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM orders WHERE status = ?", Integer.class, status);
    }

    List<Map<String, Object>> batchLogs() {
        return jdbc.queryForList("SELECT * FROM batch_log ORDER BY id");
    }

    /** Mọi đơn đã vào kho có đúng 1 dòng lịch sử status 1, khớp kho và thời điểm lưu kho. */
    void assertOneStoredHistoryPerStoredOrder() {
        assertThat(
                        jdbc.queryForList(
                                """
                                SELECT o.order_code FROM orders o
                                  LEFT JOIN order_history h
                                         ON h.order_id = o.id AND h.status = 1
                                        AND h.warehouse_id = o.warehouse_id
                                        AND h.performed_at = o.stored_at
                                 GROUP BY o.id
                                HAVING count(h.id) <> CASE WHEN o.status = 0 THEN 0 ELSE 1 END
                                """,
                                String.class))
                .isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM order_history", Integer.class))
                .isEqualTo(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM orders WHERE status <> 0", Integer.class));
    }

    /** Chạy đúng câu đối soát vận hành (thiết kế 2.2.6): kết quả rỗng nghĩa là số chỗ khớp. */
    void assertCapacityReconciles() throws Exception {
        String file = Files.readString(Path.of("../docs/db/ops/check_capacity.sql"));
        // Chỉ lấy câu SELECT đầu file; phần sau dấu ';' là hướng dẫn sửa lệch trong comment.
        String select = file.substring(0, file.indexOf(';'));
        assertThat(jdbc.queryForList(select)).isEmpty();
    }
}
