package com.hhl.wms.repository;

import com.hhl.wms.dto.label.LabelOrder;
import com.hhl.wms.dto.label.LabelOrder.Party;
import com.hhl.wms.dto.label.LabelOrder.Warehouse;
import com.hhl.wms.entity.OrderStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** SQL của F-07 (thiết kế 2.7.7). */
@Repository
public class LabelRepository {

    /** Q-LB-1. {@code IN (:codes)} tương đương {@code = ANY(:orderCodes)} của thiết kế. */
    private static final String SELECT_ORDERS =
            """
            SELECT o.order_code, o.status, o.created_at,
                   o.supplier_name, o.supplier_address, o.supplier_phone,
                   o.receiver_name, o.receiver_address, o.receiver_phone,
                   w.code AS wh_code, w.name AS wh_name, w.address AS wh_address
              FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id
             WHERE o.order_code IN (:codes)
            """;

    private final JdbcClient jdbc;

    public LabelRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Các đơn có mã trong danh sách, không theo thứ tự nào; mã không tồn tại thì không có trong kết
     * quả.
     *
     * <p>Transaction chỉ bao quanh câu đọc này, không bao cả lúc vẽ file, để không giữ connection
     * trong khi tạo ảnh và ghi Excel. Một câu SELECT luôn đọc trên một snapshot nên trạng thái và
     * dữ liệu của các đơn nhất quán với nhau; không khóa dòng nên không làm chậm xác nhận giao.
     */
    @Transactional(readOnly = true)
    public List<LabelOrder> findByCodes(Collection<String> orderCodes) {
        if (orderCodes.isEmpty()) {
            return List.of(); // "IN ()" sai cú pháp SQL
        }
        return jdbc.sql(SELECT_ORDERS)
                .param("codes", orderCodes)
                .query((rs, i) -> toLabelOrder(rs))
                .list();
    }

    private static LabelOrder toLabelOrder(ResultSet rs) throws SQLException {
        String whCode = rs.getString("wh_code");
        return new LabelOrder(
                rs.getString("order_code"),
                OrderStatus.of(rs.getShort("status")),
                OrderQueryRepository.time(rs, "created_at"),
                toParty(rs, "supplier"),
                toParty(rs, "receiver"),
                whCode == null
                        ? null
                        : new Warehouse(
                                whCode, rs.getString("wh_name"), rs.getString("wh_address")));
    }

    /** {@code side}: tiền tố cột, {@code supplier} hoặc {@code receiver}. */
    private static Party toParty(ResultSet rs, String side) throws SQLException {
        return new Party(
                rs.getString(side + "_name"),
                rs.getString(side + "_address"),
                rs.getString(side + "_phone"));
    }
}
