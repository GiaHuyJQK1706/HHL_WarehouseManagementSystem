package com.hhl.wms.batch;

import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Khóa chống 2 lượt cùng một batch chạy chồng nhau (NFR-04, BR-08, thiết kế 2.8.5), dùng advisory
 * lock của PostgreSQL. Khóa nằm ở DB nên vẫn đúng khi chạy nhiều instance BE.
 *
 * <p>{@link Propagation#MANDATORY}: khóa và giới hạn chờ chỉ có hiệu lực trong transaction đang mở.
 * Gọi ngoài transaction thì khóa bị nhả ngay sau câu SELECT, nên chặn luôn từ đầu.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class BatchLockService {

    private final JdbcTemplate jdbc;

    public BatchLockService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Q-DP-1: thử lấy khóa, không chờ. {@code false} nghĩa là lượt khác đang giữ. Khóa tự nhả khi
     * transaction commit, rollback hoặc mất kết nối, nên không cần hàm unlock.
     */
    public boolean tryLock(String key) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT pg_try_advisory_xact_lock(hashtext(?))", Boolean.class, key));
    }

    /**
     * Giới hạn thời gian chờ khóa dòng và thời gian chạy mỗi câu SQL của transaction hiện tại. Quá
     * hạn thì PostgreSQL báo lỗi và lượt chạy rollback, thay vì treo giữ khóa mãi.
     */
    public void limitWaits(Duration lockTimeout, Duration statementTimeout) {
        // set_config(..., true) tương đương SET LOCAL, nhưng nhận được tham số bind. Đơn vị: ms.
        jdbc.query(
                """
                SELECT set_config('lock_timeout', ?, true),
                       set_config('statement_timeout', ?, true)
                """,
                rs -> {},
                String.valueOf(lockTimeout.toMillis()),
                String.valueOf(statementTimeout.toMillis()));
    }
}
