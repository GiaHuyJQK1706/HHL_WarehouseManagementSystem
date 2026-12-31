package com.hhl.wms.batch;

import com.hhl.wms.batch.BatchLogService.Counts;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Khung chung của 1 lượt batch (thiết kế 2.8.3, 2.9.3): mở transaction chính (gọi là T1), lấy khóa
 * lượt, chạy phần nghiệp vụ và ghi {@code batch_log}. BATCH-01 và BATCH-02 dùng chung để phần khóa
 * và xử lý lỗi chỉ viết ở một chỗ.
 *
 * <p>T1 mở bằng {@link TransactionTemplate} thay vì {@code @Transactional} để khi {@link #run} trả
 * về thì T1 <b>đã commit xong</b>. Nhờ vậy nơi gọi có thể làm tiếp những việc không rollback được,
 * như gửi mail.
 */
@Component
public class BatchRunner {

    private static final Logger log = LoggerFactory.getLogger(BatchRunner.class);

    /** Thông tin của 1 lượt; {@code runAt} dùng chung cho mọi mốc thời gian trong lượt. */
    public record Trigger(BatchJob job, TriggerType type, String by, OffsetDateTime runAt) {}

    /** Khóa lượt và giới hạn chờ, lấy từ cấu hình của từng batch. */
    public record Limits(String lockKey, Duration lockTimeout, Duration statementTimeout) {}

    /** Kết quả lượt đã commit, kèm id dòng {@code batch_log} (đang RUNNING). */
    public record Committed<T>(long logId, T result) {}

    private final BatchLockService batchLock;
    private final BatchLogService batchLog;
    private final TransactionTemplate tx;

    public BatchRunner(
            BatchLockService batchLock,
            BatchLogService batchLog,
            PlatformTransactionManager txManager) {
        this.batchLock = batchLock;
        this.batchLog = batchLog;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Chạy {@code work} trong T1. {@code work} lỗi thì T1 rollback, {@code batch_log} ghi FAILED và
     * lỗi được ném tiếp.
     *
     * @return rỗng nếu lượt khác cùng batch đang chạy (đã ghi {@code batch_log} SKIPPED)
     */
    public <T> Optional<Committed<T>> run(Trigger trigger, Limits limits, Supplier<T> work) {
        // Gán trong T1 ngay sau khi có khóa, để khi T1 lỗi vẫn biết phải ghi FAILED vào dòng nào.
        AtomicReference<Long> logId = new AtomicReference<>();
        Committed<T> committed;
        try {
            committed =
                    tx.execute(status -> {
                        batchLock.limitWaits(limits.lockTimeout(), limits.statementTimeout());
                        if (!batchLock.tryLock(limits.lockKey())) {
                            status.setRollbackOnly();
                            return null;
                        }
                        logId.set(
                                batchLog.start(
                                        trigger.job(),
                                        trigger.type(),
                                        trigger.by(),
                                        trigger.runAt()));
                        return new Committed<>(logId.get(), work.get());
                    });
        } catch (RuntimeException | Error e) {
            recordFailure(trigger.job(), logId.get(), e);
            throw e;
        }

        if (committed == null) {
            batchLog.skipped(trigger.job(), trigger.type(), trigger.by(), trigger.runAt());
            log.info(
                    "[{}] skipped, another run holds the lock: trigger={} by={}",
                    trigger.job(),
                    trigger.type(),
                    trigger.by());
        }
        return Optional.ofNullable(committed);
    }

    /**
     * Ghi SUCCESS. T1 đã commit nên lượt chạy đã thành công: nếu ghi log lỗi thì chỉ cảnh báo,
     * không báo thất bại cho những đơn thực tế đã được xử lý.
     */
    public void succeed(
            BatchJob job, long logId, OffsetDateTime finishedAt, Counts counts, String message) {
        try {
            batchLog.succeed(logId, finishedAt, counts, message);
        } catch (RuntimeException e) {
            log.error("[{}] id={} committed but batch_log was not updated", job, logId, e);
        }
    }

    /** {@code "K-LH:3, K-TTT:12"}: số đơn theo kho, để ghi vào {@code batch_log.message}. */
    public static String describe(Map<String, Long> ordersByWarehouse) {
        return ordersByWarehouse.entrySet().stream()
                .map(e -> e.getKey() + ":" + e.getValue())
                .collect(Collectors.joining(", "));
    }

    /** Ghi FAILED. Nếu DB sập nên không ghi được log thì vẫn giữ lỗi gốc để ném tiếp. */
    private void recordFailure(BatchJob job, Long logId, Throwable cause) {
        String message = NestedExceptionUtils.getMostSpecificCause(cause).toString();
        log.error("[{}] id={} failed, rolled back: {}", job, logId, message);
        if (logId == null) {
            return; // lỗi trước khi lấy được khóa, chưa có dòng log
        }
        try {
            batchLog.fail(logId, message);
        } catch (RuntimeException e) {
            cause.addSuppressed(e);
        }
    }
}
