package com.hhl.wms.common;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ghi lịch sử đơn: mỗi lần tạo hoặc đổi trạng thái ghi đúng 1 dòng {@code order_history} (NFR-02,
 * thiết kế 2.7.0). Dùng chung cho tạo đơn, import, điều phối, xác nhận giao và hoàn hàng.
 *
 * <p>Ghi bằng JDBC (Q-CR-3) thay vì JPA: bảng chỉ thêm mới, không đọc lại trong cùng request, và
 * batch insert được (PK {@code IDENTITY} làm Hibernate tắt JDBC batch).
 *
 * <p>{@link Propagation#MANDATORY}: lịch sử phải nằm cùng transaction với thay đổi của đơn, để
 * rollback thì cả hai cùng mất (A-07); gọi ngoài transaction sẽ ném {@code
 * IllegalTransactionStateException}.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OrderHistoryWriter {

    private static final String INSERT_SQL =
            """
            INSERT INTO order_history
                   (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    /**
     * Q-IM-1: lịch sử trạng thái 0 cho các đơn vừa import, lấy người tạo/thời điểm từ chính đơn.
     * Tìm theo {@code order_code} nên không cần lấy lại id sau batch insert.
     */
    private static final String INSERT_CREATED_BY_CODES_SQL =
            """
            INSERT INTO order_history
                   (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
            SELECT id, NULL, 0, NULL, created_by, created_at FROM orders WHERE order_code = ANY(?)
            """;

    /** Kích thước lô cho batch insert (đồng bộ với import, thiết kế 2.7.4). */
    static final int BATCH_SIZE = 100;

    private final JdbcTemplate jdbc;

    public OrderHistoryWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void write(HistoryEntry entry) {
        jdbc.update(INSERT_SQL, ps -> bind(ps, entry));
    }

    /** Ghi nhiều dòng theo lô 100 (BATCH-01, BATCH-02 xử lý tối đa 100 đơn/lượt). */
    public void writeAll(List<HistoryEntry> entries) {
        if (!entries.isEmpty()) {
            jdbc.batchUpdate(INSERT_SQL, entries, BATCH_SIZE, OrderHistoryWriter::bind);
        }
    }

    /** Import (F-04): ghi trạng thái 0 cho mọi đơn có mã trong danh sách, trả số dòng đã ghi. */
    public int writeCreated(Collection<String> orderCodes) {
        if (orderCodes.isEmpty()) {
            return 0;
        }
        String[] codes = orderCodes.toArray(String[]::new);
        return jdbc.update(
                INSERT_CREATED_BY_CODES_SQL,
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("varchar", codes)));
    }

    private static void bind(PreparedStatement ps, HistoryEntry e) throws SQLException {
        ps.setLong(1, e.orderId());
        if (e.warehouseId() == null) {
            ps.setNull(2, Types.BIGINT);
        } else {
            ps.setLong(2, e.warehouseId());
        }
        ps.setShort(3, e.status().value());
        ps.setString(4, e.failReasonCode());
        ps.setString(5, e.performedBy());
        // pgjdbc ánh xạ OffsetDateTime → TIMESTAMPTZ, giữ đúng thời điểm (không phụ thuộc múi giờ
        // JVM).
        ps.setObject(6, e.performedAt(), Types.TIMESTAMP_WITH_TIMEZONE);
    }
}
