package com.hhl.wms.repository;

import com.hhl.wms.service.mail.ReturnedOrder;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL của BATCH-02 (thiết kế 2.9.6). Mọi hàm chạy trong transaction của {@code ReturnService}. */
@Repository
public class ReturnRepository {

    /**
     * Q-RT-1: đơn giao thất bại đủ số lần, giao sớm nhất trước. {@code SKIP LOCKED}: đơn đang được
     * xác nhận giao thì để lượt sau, không chờ (C-02). {@code OF o}: chỉ khóa đơn, dòng kho khóa ở
     * bước cuối theo thứ tự id.
     *
     * <p>{@code delivered_at <= runAt}: đơn vừa được xác nhận giao sau lúc bắt đầu lượt để lượt
     * sau, nếu không ngày hoàn (= runAt) sẽ sớm hơn ngày giao và lịch sử đơn bị đảo thứ tự.
     */
    private static final String LOCK_OVERDUE_ORDERS =
            """
            SELECT o.id, o.order_code, o.warehouse_id, w.code AS warehouse_code, o.fail_count,
                   o.supplier_name, o.supplier_address, o.supplier_email,
                   o.receiver_name, o.receiver_address, o.receiver_email
              FROM orders o JOIN warehouse w ON w.id = o.warehouse_id
             WHERE o.status = 3 AND o.fail_count >= ? AND o.delivered_at <= ?
             ORDER BY o.delivered_at, o.id LIMIT ? FOR UPDATE OF o SKIP LOCKED
            """;

    /** Q-RT-2. */
    private static final String MARK_RETURNED =
            """
            UPDATE orders SET status = 4, returned_at = ?, updated_at = ?
             WHERE id = ? AND status = 3
            """;

    private final JdbcTemplate jdbc;

    public ReturnRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ReturnedOrder> lockOverdueOrders(
            int minFailCount, OffsetDateTime runAt, int limit) {
        return jdbc.query(
                LOCK_OVERDUE_ORDERS,
                ps -> {
                    ps.setInt(1, minFailCount);
                    ps.setObject(2, runAt, Types.TIMESTAMP_WITH_TIMEZONE);
                    ps.setInt(3, limit);
                },
                (rs, i) ->
                        new ReturnedOrder(
                                rs.getLong("id"),
                                rs.getString("order_code"),
                                rs.getLong("warehouse_id"),
                                rs.getString("warehouse_code"),
                                rs.getInt("fail_count"),
                                party(rs, "supplier"),
                                party(rs, "receiver")));
    }

    /** Chuyển các đơn đã khóa sang Hoàn hàng, gửi trong 1 lô JDBC. */
    public void markReturned(List<ReturnedOrder> orders, OffsetDateTime runAt) {
        int[][] updated =
                jdbc.batchUpdate(
                        MARK_RETURNED,
                        orders,
                        orders.size(),
                        (ps, o) -> {
                            ps.setObject(1, runAt, Types.TIMESTAMP_WITH_TIMEZONE);
                            ps.setObject(2, runAt, Types.TIMESTAMP_WITH_TIMEZONE);
                            ps.setLong(3, o.id());
                        });
        // Đơn đã khóa ở Q-RT-1 nên phải cập nhật đủ; thiếu là lỗi logic → rollback cả lượt.
        if (Arrays.stream(updated).flatMapToInt(Arrays::stream).anyMatch(n -> n != 1)) {
            throw new IllegalStateException("Some locked orders are no longer in status 3");
        }
    }

    private static ReturnedOrder.Party party(ResultSet rs, String prefix) throws SQLException {
        return new ReturnedOrder.Party(
                rs.getString(prefix + "_name"),
                rs.getString(prefix + "_address"),
                rs.getString(prefix + "_email"));
    }
}
