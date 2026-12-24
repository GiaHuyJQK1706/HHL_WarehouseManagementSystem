package com.hhl.wms.service;

import java.sql.Types;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nơi duy nhất được đổi số chỗ trống {@code warehouse.available} (BR-05, BR-06). Khóa dòng kho rồi
 * cập nhật <b>theo chênh lệch</b>, không ghi đè giá trị tuyệt đối, nên các lượt cộng và trừ chạy
 * cùng lúc không làm mất nhau.
 *
 * <p>{@link Propagation#MANDATORY}: phải cùng transaction với việc đổi trạng thái đơn (BR-08). Nơi
 * gọi cho nhiều kho phải đi theo id kho tăng dần để 2 transaction không chờ chéo nhau (I-5).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class WarehouseCapacityService {

    /**
     * Khóa dòng kho. Dùng {@code FOR NO KEY UPDATE}, không dùng {@code FOR UPDATE} (thiết kế
     * 2.7.0): vẫn chặn mọi transaction khác đổi số chỗ, nhưng không xung đột với khóa {@code KEY
     * SHARE}.
     *
     * <p>PostgreSQL tự lấy {@code KEY SHARE} trên dòng kho để kiểm khóa ngoại, mỗi khi gán kho cho
     * đơn hoặc ghi lịch sử; tức là trước bước khóa kho, và theo thứ tự đơn chứ không theo id kho.
     * Với {@code FOR UPDATE}, 2 transaction cùng ghi lịch sử của 1 kho rồi cùng khóa kho đó sẽ
     * deadlock.
     */
    private static final String LOCK =
            "SELECT available FROM warehouse WHERE id = :id FOR NO KEY UPDATE";

    private final JdbcClient jdbc;

    public WarehouseCapacityService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Q-DP-5: trừ {@code n} chỗ khi đơn vào kho.
     *
     * @throws IllegalStateException không đủ chỗ: lỗi logic ở nơi gọi, cả transaction phải rollback
     */
    public void reserve(long warehouseId, int n, OffsetDateTime at) {
        int available = lock(warehouseId, n);
        int updated =
                jdbc.sql(
                                """
                                UPDATE warehouse SET available = available - :n, updated_at = :at
                                 WHERE id = :id AND available >= :n
                                """)
                        .param("n", n)
                        .param("at", at, Types.TIMESTAMP_WITH_TIMEZONE)
                        .param("id", warehouseId)
                        .update();
        if (updated != 1) {
            throw new IllegalStateException(
                    "Warehouse id=%d has %d free slot(s), cannot reserve %d"
                            .formatted(warehouseId, available, n));
        }
    }

    /** Q-DV-3: trả {@code n} chỗ khi giao thành công hoặc hoàn hàng, không vượt sức chứa. */
    public void release(long warehouseId, int n, OffsetDateTime at) {
        lock(warehouseId, n);
        jdbc.sql(
                        """
                        UPDATE warehouse
                           SET available = LEAST(capacity, available + :n), updated_at = :at
                         WHERE id = :id
                        """)
                .param("n", n)
                .param("at", at, Types.TIMESTAMP_WITH_TIMEZONE)
                .param("id", warehouseId)
                .update();
    }

    private int lock(long warehouseId, int n) {
        if (n <= 0) {
            throw new IllegalArgumentException("n must be positive: " + n);
        }
        return jdbc.sql(LOCK).param("id", warehouseId).query(Integer.class).single();
    }
}
