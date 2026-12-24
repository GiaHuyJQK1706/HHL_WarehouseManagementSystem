package com.hhl.wms.batch;

import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nhật ký các lượt batch ở bảng {@code batch_log} (thiết kế 2.8.7).
 *
 * <p>{@link Propagation#REQUIRES_NEW}: mỗi lần ghi là 1 transaction riêng, commit ngay. Nhờ vậy
 * lượt đang chạy nhìn thấy được (RUNNING), và log vẫn còn khi transaction chính của lượt rollback.
 */
@Service
@Transactional(propagation = Propagation.REQUIRES_NEW)
public class BatchLogService {

    private static final Logger log = LoggerFactory.getLogger(BatchLogService.class);

    /** Dòng RUNNING cũ hơn mức này lúc khởi động là của lượt bị ngắt (E-07). */
    static final Duration INTERRUPTED_AFTER = Duration.ofMinutes(30);

    /** Số liệu của 1 lượt; ý nghĩa từng cột theo batch ở thiết kế 2.2.2. */
    public record Counts(int total, int success, int skipped, int error) {}

    private final JdbcClient jdbc;
    private final Clock clock;

    public BatchLogService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Lượt đã lấy được khóa và bắt đầu chạy: ghi RUNNING, trả id dòng log. */
    public long start(BatchJob job, TriggerType trigger, String by, OffsetDateTime startedAt) {
        return insert(job, trigger, by, "RUNNING", startedAt, null);
    }

    /** Lượt bị bỏ qua vì lượt khác đang giữ khóa. */
    public void skipped(BatchJob job, TriggerType trigger, String by, OffsetDateTime startedAt) {
        insert(job, trigger, by, "SKIPPED", startedAt, OffsetDateTime.now(clock));
    }

    public void succeed(long id, OffsetDateTime finishedAt, Counts counts, String message) {
        jdbc.sql(
                        """
                        UPDATE batch_log
                           SET status = 'SUCCESS', finished_at = :finishedAt, total_count = :total,
                               success_count = :success, skipped_count = :skipped,
                               error_count = :error, message = :message
                         WHERE id = :id
                        """)
                .param("finishedAt", finishedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .param("total", counts.total())
                .param("success", counts.success())
                .param("skipped", counts.skipped())
                .param("error", counts.error())
                .param("message", message, Types.VARCHAR)
                .param("id", id)
                .update();
    }

    public void fail(long id, String message) {
        jdbc.sql(
                        """
                        UPDATE batch_log
                           SET status = 'FAILED', finished_at = :finishedAt, message = :message
                         WHERE id = :id
                        """)
                .param("finishedAt", OffsetDateTime.now(clock), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("message", message, Types.VARCHAR)
                .param("id", id)
                .update();
    }

    /**
     * E-07: BE bị tắt giữa lượt thì DB đã tự hủy transaction và nhả khóa, chỉ còn dòng log kẹt ở
     * RUNNING. Khi khởi động lại, chuyển các dòng đó sang FAILED.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void closeInterruptedRuns() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        int closed =
                jdbc.sql(
                                """
                                UPDATE batch_log
                                   SET status = 'FAILED', finished_at = :now, message = 'interrupted'
                                 WHERE status = 'RUNNING' AND started_at < :before
                                """)
                        .param("now", now, Types.TIMESTAMP_WITH_TIMEZONE)
                        .param(
                                "before",
                                now.minus(INTERRUPTED_AFTER),
                                Types.TIMESTAMP_WITH_TIMEZONE)
                        .update();
        if (closed > 0) {
            log.warn("Marked {} interrupted batch run(s) as FAILED", closed);
        }
    }

    private long insert(
            BatchJob job,
            TriggerType trigger,
            String by,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt) {
        return jdbc.sql(
                        """
                        INSERT INTO batch_log
                               (job_name, trigger_type, triggered_by, status, started_at, finished_at)
                        VALUES (:job, :trigger, :by, :status, :startedAt, :finishedAt)
                        RETURNING id
                        """)
                .param("job", job.name())
                .param("trigger", trigger.name())
                .param("by", by)
                .param("status", status)
                .param("startedAt", startedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .param("finishedAt", finishedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .query(Long.class)
                .single();
    }
}
