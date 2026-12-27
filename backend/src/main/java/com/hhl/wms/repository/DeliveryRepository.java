package com.hhl.wms.repository;

import com.hhl.wms.entity.OrderStatus;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL của F-08 (thiết kế 2.7.8). Mọi hàm chạy trong transaction của {@code DeliveryService}. */
@Repository
public class DeliveryRepository {

    /** Đơn đang bị khóa. {@code warehouseId} chỉ null khi đơn chưa điều phối (status 0). */
    public record LockedOrder(long id, OrderStatus status, Long warehouseId) {}

    /**
     * Q-DV-1. Nếu transaction khác đang giữ đơn thì câu này chờ, và khi chạy tiếp trả về dữ liệu
     * <b>mới nhất vừa commit</b> (READ COMMITTED), nên trạng thái đọc được luôn là trạng thái thật.
     */
    private static final String LOCK_ORDER =
            "SELECT id, status, warehouse_id FROM orders WHERE order_code = :code FOR UPDATE";

    /** Q-DV-2. */
    private static final String UPDATE_ORDER =
            """
            UPDATE orders SET status = :status, delivered_at = :at,
                   fail_count = fail_count + :inc, updated_at = :at
             WHERE id = :id
            RETURNING fail_count
            """;

    private final JdbcClient jdbc;

    public DeliveryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean failReasonExists(String code) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM fail_reason WHERE code = :code)")
                .param("code", code)
                .query(Boolean.class)
                .single();
    }

    public Optional<LockedOrder> lockByCode(String orderCode) {
        return jdbc.sql(LOCK_ORDER)
                .param("code", orderCode)
                .query((rs, i) ->
                        new LockedOrder(
                                rs.getLong("id"),
                                OrderStatus.of(rs.getShort("status")),
                                rs.getObject("warehouse_id", Long.class)))
                .optional();
    }

    /** Ghi kết quả giao, trả số lần thất bại sau cập nhật (chỉ tăng khi {@code FAILED}). */
    public int updateResult(long orderId, OrderStatus result, OffsetDateTime at) {
        return jdbc.sql(UPDATE_ORDER)
                .param("status", result.value())
                .param("at", at, Types.TIMESTAMP_WITH_TIMEZONE)
                .param("inc", result == OrderStatus.FAILED ? 1 : 0)
                .param("id", orderId)
                .query(Integer.class)
                .single();
    }
}
