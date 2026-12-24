package com.hhl.wms.repository;

import com.hhl.wms.service.dispatch.WarehouseSelector.Assignment;
import com.hhl.wms.service.dispatch.WarehouseSelector.Order;
import com.hhl.wms.service.dispatch.WarehouseSelector.Warehouse;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQL của BATCH-01 (thiết kế 2.8.5). Mọi hàm chạy trong transaction của {@code DispatchService}.
 */
@Repository
public class DispatchRepository {

    /**
     * Q-DP-2: đơn mới, cũ nhất trước (BR-01). {@code SKIP LOCKED}: đơn đang bị transaction khác giữ
     * thì để lượt sau, không chờ.
     *
     * <p>{@code created_at <= runAt}: đơn vừa tạo sau lúc bắt đầu lượt để lượt sau, nếu không ngày
     * lưu kho (= runAt) sẽ sớm hơn ngày tạo và lịch sử đơn bị đảo thứ tự.
     */
    private static final String LOCK_NEW_ORDERS =
            """
            SELECT id, order_code, receiver_lat, receiver_lon FROM orders
             WHERE status = 0 AND created_at <= ?
             ORDER BY created_at, id LIMIT ? FOR UPDATE SKIP LOCKED
            """;

    /** Q-DP-3: không khóa, xem lý do ở {@code DispatchService}. */
    private static final String SELECT_WAREHOUSES =
            "SELECT id, code, latitude, longitude, available FROM warehouse ORDER BY code";

    /** Q-DP-4. */
    private static final String MARK_STORED =
            """
            UPDATE orders SET status = 1, warehouse_id = ?, stored_at = ?, updated_at = ?
             WHERE id = ? AND status = 0
            """;

    private final JdbcTemplate jdbc;

    public DispatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Order> lockNewOrders(OffsetDateTime runAt, int limit) {
        return jdbc.query(
                LOCK_NEW_ORDERS,
                ps -> {
                    ps.setObject(1, runAt, Types.TIMESTAMP_WITH_TIMEZONE);
                    ps.setInt(2, limit);
                },
                (rs, i) ->
                        new Order(
                                rs.getLong("id"),
                                rs.getString("order_code"),
                                rs.getDouble("receiver_lat"),
                                rs.getDouble("receiver_lon")));
    }

    public List<Warehouse> findWarehouses() {
        return jdbc.query(
                SELECT_WAREHOUSES,
                (rs, i) ->
                        new Warehouse(
                                rs.getLong("id"),
                                rs.getString("code"),
                                rs.getDouble("latitude"),
                                rs.getDouble("longitude"),
                                rs.getInt("available")));
    }

    /** Chuyển các đơn đã xếp sang Lưu kho, gửi trong 1 lô JDBC. */
    public void markStored(List<Assignment> assigned, OffsetDateTime runAt) {
        if (assigned.isEmpty()) {
            return;
        }
        int[][] updated =
                jdbc.batchUpdate(
                        MARK_STORED,
                        assigned,
                        assigned.size(),
                        (ps, a) -> {
                            ps.setLong(1, a.warehouse().id());
                            ps.setObject(2, runAt, Types.TIMESTAMP_WITH_TIMEZONE);
                            ps.setObject(3, runAt, Types.TIMESTAMP_WITH_TIMEZONE);
                            ps.setLong(4, a.order().id());
                        });
        // Các đơn đã được khóa ở Q-DP-2 nên phải cập nhật đủ; thiếu là lỗi logic → rollback cả
        // lượt.
        if (Arrays.stream(updated).flatMapToInt(Arrays::stream).anyMatch(n -> n != 1)) {
            throw new IllegalStateException("Some locked orders are no longer in status 0");
        }
    }
}
