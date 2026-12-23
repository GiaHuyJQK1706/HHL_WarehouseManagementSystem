package com.hhl.wms.repository;

import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.dto.master.FailReasonDto;
import com.hhl.wms.dto.order.OrderDetail;
import com.hhl.wms.dto.order.OrderDetail.History;
import com.hhl.wms.dto.order.OrderDetail.PartyDetail;
import com.hhl.wms.dto.order.OrderDetail.WarehouseDetail;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderListItem.PartyView;
import com.hhl.wms.dto.order.OrderListItem.WarehouseRef;
import com.hhl.wms.entity.OrderStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Truy vấn đơn: danh sách (F-02, Q-LS-1 / Q-LS-2) bằng SQL động, chi tiết (F-06, Q-DT-1 / Q-DT-2).
 *
 * <p>Dùng {@link NamedParameterJdbcTemplate} thay vì JPA Specification: chỉ đọc, cần đúng câu SQL
 * để PostgreSQL dùng index GIN {@code pg_trgm} (ILIKE '%x%') và {@code
 * ix_orders_wh_status_created}. Mọi giá trị đi qua tham số bind, không nối chuỗi vào SQL.
 */
@Repository
public class OrderQueryRepository {

    private static final String FROM =
            " FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id";

    private static final String SELECT_COLUMNS =
            """
            SELECT o.order_code, o.created_at, o.status, w.code AS wh_code, w.name AS wh_name,
                   o.supplier_name, o.supplier_address, o.supplier_phone, o.supplier_email,
                   o.receiver_name, o.receiver_address, o.receiver_phone, o.receiver_email,
                   o.stored_at, o.delivered_at, o.fail_count, o.returned_at\
            """;

    /** Q-DT-1. */
    private static final String SELECT_DETAIL =
            """
            SELECT o.id, o.order_code, o.created_at, o.status,
                   w.code AS wh_code, w.name AS wh_name, w.address AS wh_address,
                   o.supplier_name, o.supplier_address, o.supplier_phone, o.supplier_email,
                   o.supplier_lat, o.supplier_lon,
                   o.receiver_name, o.receiver_address, o.receiver_phone, o.receiver_email,
                   o.receiver_lat, o.receiver_lon,
                   o.stored_at, o.delivered_at, o.fail_count, o.returned_at
              FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id
             WHERE o.order_code = :orderCode
            """;

    /** Q-DT-2: {@code id} phá hòa khi 2 lần đổi trạng thái trùng thời điểm. */
    private static final String SELECT_HISTORIES =
            """
            SELECT h.performed_at, h.status, w.code AS wh_code,
                   h.fail_reason_code, fr.description AS fail_reason, h.performed_by
              FROM order_history h
              LEFT JOIN warehouse   w  ON w.id    = h.warehouse_id
              LEFT JOIN fail_reason fr ON fr.code = h.fail_reason_code
             WHERE h.order_id = :orderId
             ORDER BY h.performed_at DESC, h.id DESC
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public OrderQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Điều kiện đã chuẩn hóa: {@code null} / rỗng nghĩa là không lọc theo tiêu chí đó. */
    public record Filter(
            String orderCode, String phone, List<Integer> statuses, List<Long> warehouseIds) {}

    /** Q-LS-1. */
    public long count(Filter filter) {
        Where where = where(filter);
        Long n =
                jdbc.queryForObject("SELECT count(*)" + FROM + where.sql, where.params, Long.class);
        return n == null ? 0 : n;
    }

    /** Q-LS-2: trang {@code page} (từ 1), mới nhất trước; {@code id} phá hòa khi trùng giờ tạo. */
    public List<OrderListItem> findPage(Filter filter, int page, int size) {
        Where where = where(filter);
        where.params.addValue("limit", size).addValue("offset", (long) (page - 1) * size);
        String sql =
                SELECT_COLUMNS
                        + FROM
                        + where.sql
                        + " ORDER BY o.created_at DESC, o.id DESC LIMIT :limit OFFSET :offset";
        return jdbc.query(sql, where.params, (rs, i) -> toItem(rs));
    }

    /** Chi tiết đơn kèm lịch sử; rỗng nếu mã không tồn tại. */
    public Optional<OrderDetail> findDetail(String orderCode) {
        // Đọc hết dòng đơn rồi mới truy vấn lịch sử: DetailRow giữ id, vì id không trả ra API.
        return jdbc
                .query(
                        SELECT_DETAIL,
                        new MapSqlParameterSource("orderCode", orderCode),
                        (rs, i) -> toDetailRow(rs))
                .stream()
                .findFirst()
                .map(row -> row.toDetail(findHistories(row.id())));
    }

    private List<History> findHistories(long orderId) {
        return jdbc.query(
                SELECT_HISTORIES,
                new MapSqlParameterSource("orderId", orderId),
                (rs, i) -> toHistory(rs));
    }

    private record Where(String sql, MapSqlParameterSource params) {}

    /** Ghép điều kiện động {@code <W>} của F-02, chỉ thêm phần có giá trị. */
    private static Where where(Filter f) {
        List<String> conditions = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (f.orderCode() != null) {
            // ILIKE: không phân biệt hoa/thường; '\' là ký tự escape mặc định của LIKE trong PG.
            conditions.add("o.order_code ILIKE :orderCode");
            params.addValue("orderCode", contains(f.orderCode()));
        }
        if (f.phone() != null) {
            conditions.add("(o.supplier_phone LIKE :phone OR o.receiver_phone LIKE :phone)");
            params.addValue("phone", contains(f.phone()));
        }
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            // NamedParameterJdbcTemplate tự bung List thành "?, ?, …"; IN (…) tương đương
            // "= ANY(:arr)" của thiết kế và dùng cùng index, mà không cần tạo java.sql.Array.
            conditions.add("o.status IN (:statuses)");
            params.addValue("statuses", f.statuses());
        }
        if (f.warehouseIds() != null && !f.warehouseIds().isEmpty()) {
            conditions.add("o.warehouse_id IN (:whIds)");
            params.addValue("whIds", f.warehouseIds());
        }
        String sql = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        return new Where(sql, params);
    }

    /**
     * {@code %kw%} sau khi escape {@code \ % _}: người dùng gõ "_" hay "%" thì tìm đúng ký tự đó,
     * không thành ký tự đại diện.
     */
    static String contains(String keyword) {
        String escaped = keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    /**
     * Driver PostgreSQL trả TIMESTAMPTZ ở offset UTC; đổi sang giờ VN để JSON ra {@code +07:00}
     * (AD-09). Cùng một thời điểm, chỉ khác cách hiển thị.
     */
    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        OffsetDateTime t = rs.getObject(column, OffsetDateTime.class);
        return t == null ? null : t.atZoneSameInstant(ClockConfig.ZONE).toOffsetDateTime();
    }

    private static OrderListItem toItem(ResultSet rs) throws SQLException {
        OrderStatus status = OrderStatus.of(rs.getShort("status"));
        String whCode = rs.getString("wh_code");
        return new OrderListItem(
                rs.getString("order_code"),
                time(rs, "created_at"),
                status.value(),
                status.label(),
                whCode == null ? null : new WarehouseRef(whCode, rs.getString("wh_name")),
                new PartyView(
                        rs.getString("supplier_name"),
                        rs.getString("supplier_address"),
                        rs.getString("supplier_phone"),
                        rs.getString("supplier_email")),
                new PartyView(
                        rs.getString("receiver_name"),
                        rs.getString("receiver_address"),
                        rs.getString("receiver_phone"),
                        rs.getString("receiver_email")),
                time(rs, "stored_at"),
                time(rs, "delivered_at"),
                rs.getShort("fail_count"),
                time(rs, "returned_at"));
    }

    /** 1 dòng Q-DT-1, chưa có lịch sử. */
    private record DetailRow(
            long id,
            String orderCode,
            OffsetDateTime createdAt,
            OrderStatus status,
            WarehouseDetail warehouse,
            OffsetDateTime storedAt,
            OffsetDateTime deliveredAt,
            int failCount,
            OffsetDateTime returnedAt,
            PartyDetail supplier,
            PartyDetail receiver) {

        OrderDetail toDetail(List<History> histories) {
            return new OrderDetail(
                    orderCode,
                    createdAt,
                    status.value(),
                    status.label(),
                    status.canConfirmDelivery(),
                    warehouse,
                    storedAt,
                    deliveredAt,
                    failCount,
                    returnedAt,
                    supplier,
                    receiver,
                    histories);
        }
    }

    private static DetailRow toDetailRow(ResultSet rs) throws SQLException {
        String whCode = rs.getString("wh_code");
        return new DetailRow(
                rs.getLong("id"),
                rs.getString("order_code"),
                time(rs, "created_at"),
                OrderStatus.of(rs.getShort("status")),
                whCode == null
                        ? null
                        : new WarehouseDetail(
                                whCode, rs.getString("wh_name"), rs.getString("wh_address")),
                time(rs, "stored_at"),
                time(rs, "delivered_at"),
                rs.getShort("fail_count"),
                time(rs, "returned_at"),
                toPartyDetail(rs, "supplier"),
                toPartyDetail(rs, "receiver"));
    }

    /** {@code side}: tiền tố cột, {@code supplier} hoặc {@code receiver}. */
    private static PartyDetail toPartyDetail(ResultSet rs, String side) throws SQLException {
        return new PartyDetail(
                rs.getString(side + "_name"),
                rs.getString(side + "_address"),
                rs.getString(side + "_phone"),
                rs.getString(side + "_email"),
                rs.getDouble(side + "_lat"),
                rs.getDouble(side + "_lon"));
    }

    private static History toHistory(ResultSet rs) throws SQLException {
        OrderStatus status = OrderStatus.of(rs.getShort("status"));
        String reasonCode = rs.getString("fail_reason_code");
        return new History(
                time(rs, "performed_at"),
                status.value(),
                status.label(),
                rs.getString("wh_code"),
                reasonCode == null
                        ? null
                        : new FailReasonDto(reasonCode, rs.getString("fail_reason")),
                rs.getString("performed_by"));
    }
}
