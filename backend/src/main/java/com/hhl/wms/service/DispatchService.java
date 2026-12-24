package com.hhl.wms.service;

import com.hhl.wms.batch.BatchJob;
import com.hhl.wms.batch.BatchLockService;
import com.hhl.wms.batch.BatchLogService;
import com.hhl.wms.batch.BatchLogService.Counts;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.config.DispatchProperties;
import com.hhl.wms.dto.dispatch.DispatchResult;
import com.hhl.wms.repository.DispatchRepository;
import com.hhl.wms.service.dispatch.WarehouseSelector;
import com.hhl.wms.service.dispatch.WarehouseSelector.Order;
import com.hhl.wms.service.dispatch.WarehouseSelector.Result;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F-05 Điều phối đơn: xếp đơn mới về kho gần bên nhận nhất còn chỗ. Dùng chung cho BATCH-01 và nút
 * thủ công (API-10), chung 1 khóa nên mỗi lúc chỉ 1 lượt chạy (BR-08).
 *
 * <p>Mỗi lượt là 1 transaction (gọi là T1): đơn, lịch sử và số chỗ kho cùng thành công hoặc cùng
 * rollback. {@code batch_log} ghi ở transaction riêng. T1 mở bằng {@link TransactionTemplate} thay
 * vì {@code @Transactional} để ghi kết quả <b>sau khi</b> T1 đã commit hoặc rollback xong.
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private final DispatchRepository repository;
    private final WarehouseCapacityService capacity;
    private final OrderHistoryWriter historyWriter;
    private final BatchLockService batchLock;
    private final BatchLogService batchLog;
    private final TransactionTemplate tx;
    private final DispatchProperties props;
    private final Clock clock;

    public DispatchService(
            DispatchRepository repository,
            WarehouseCapacityService capacity,
            OrderHistoryWriter historyWriter,
            BatchLockService batchLock,
            BatchLogService batchLog,
            PlatformTransactionManager txManager,
            DispatchProperties props,
            Clock clock) {
        this.repository = repository;
        this.capacity = capacity;
        this.historyWriter = historyWriter;
        this.batchLock = batchLock;
        this.batchLog = batchLog;
        this.tx = new TransactionTemplate(txManager);
        this.props = props;
        this.clock = clock;
    }

    /**
     * Chạy 1 lượt điều phối.
     *
     * @param performer username hoặc {@link HistoryEntry#SYSTEM}, ghi vào lịch sử đơn và batch_log
     * @return kết quả lượt; rỗng nếu lượt khác đang chạy (đã ghi batch_log SKIPPED)
     */
    public Optional<DispatchResult> run(TriggerType trigger, String performer) {
        // Lấy giờ 1 lần: stored_at, lịch sử và started_at của cả lượt phải bằng nhau.
        OffsetDateTime runAt = now();
        // Gán trong T1 ngay sau khi có khóa, để khi T1 lỗi vẫn biết phải ghi FAILED vào dòng nào.
        AtomicReference<Long> logId = new AtomicReference<>();

        Result result;
        try {
            result =
                    tx.execute(status -> {
                        batchLock.limitWaits(props.lockTimeout(), props.statementTimeout());
                        if (!batchLock.tryLock(props.lockKey())) {
                            status.setRollbackOnly();
                            return null;
                        }
                        logId.set(batchLog.start(BatchJob.DISPATCH, trigger, performer, runAt));
                        return dispatch(performer, runAt);
                    });
        } catch (RuntimeException | Error e) {
            recordFailure(logId.get(), e);
            throw e;
        }

        if (result == null) {
            batchLog.skipped(BatchJob.DISPATCH, trigger, performer, runAt);
            log.info(
                    "[DISPATCH] skipped, another run holds the lock: trigger={} by={}",
                    trigger,
                    performer);
            return Optional.empty();
        }
        return Optional.of(recordSuccess(logId.get(), trigger, performer, runAt, result));
    }

    /**
     * Phần nghiệp vụ trong T1 (thiết kế 2.8.3 bước 4–7). Thứ tự khóa: advisory → đơn → kho.
     *
     * <p>Đọc số chỗ kho không cần khóa: trong lúc lượt này chạy, bên khác chỉ có thể <b>cộng</b>
     * chỗ (giao thành công, hoàn hàng), nên số đã đọc không bao giờ lớn hơn thực tế (I-3).
     */
    private Result dispatch(String performer, OffsetDateTime runAt) {
        List<Order> orders = repository.lockNewOrders(runAt, props.batchSize());
        if (orders.isEmpty()) {
            return new Result(List.of(), List.of(), Map.of());
        }
        Result result = WarehouseSelector.select(orders, repository.findWarehouses());

        repository.markStored(result.assigned(), runAt);
        historyWriter.writeAll(
                result.assigned().stream()
                        .map(a ->
                                HistoryEntry.stored(
                                        a.order().id(), a.warehouse().id(), performer, runAt))
                        .toList());
        // Khóa kho sau cùng để giữ khóa ngắn nhất; reservedByWarehouse đã xếp theo id kho tăng dần.
        result.reservedByWarehouse().forEach((id, n) -> capacity.reserve(id, n, runAt));
        return result;
    }

    /**
     * T1 đã commit nên lượt chạy đã thành công: nếu ghi log lỗi thì chỉ cảnh báo, không báo thất
     * bại cho người dùng về những đơn thực tế đã được xếp kho.
     */
    private DispatchResult recordSuccess(
            long logId,
            TriggerType trigger,
            String performer,
            OffsetDateTime runAt,
            Result result) {
        OffsetDateTime finishedAt = now();
        int assigned = result.assigned().size();
        int skipped = result.skipped().size();
        int total = assigned + skipped;
        Map<String, Long> byWarehouse =
                result.assigned().stream()
                        .collect(
                                Collectors.groupingBy(
                                        a -> a.warehouse().code(),
                                        TreeMap::new,
                                        Collectors.counting()));
        try {
            batchLog.succeed(
                    logId,
                    finishedAt,
                    new Counts(total, assigned, skipped, 0),
                    summary(byWarehouse));
        } catch (RuntimeException e) {
            log.error("[DISPATCH] id={} committed but batch_log was not updated", logId, e);
        }
        log.info(
                "[DISPATCH] id={} trigger={} by={} total={} assigned={} skipped={} warehouses={}"
                        + " took={}ms",
                logId,
                trigger,
                performer,
                total,
                assigned,
                skipped,
                byWarehouse,
                Duration.between(runAt, finishedAt).toMillis());
        return new DispatchResult(logId, total, assigned, skipped, runAt, finishedAt);
    }

    /** Ghi FAILED. Nếu DB sập nên không ghi được log thì vẫn giữ lỗi gốc để ném tiếp. */
    private void recordFailure(Long logId, Throwable cause) {
        String message = NestedExceptionUtils.getMostSpecificCause(cause).toString();
        log.error("[DISPATCH] id={} failed, rolled back: {}", logId, message);
        if (logId == null) {
            return; // lỗi trước khi lấy được khóa, chưa có dòng log
        }
        try {
            batchLog.fail(logId, message);
        } catch (RuntimeException e) {
            cause.addSuppressed(e);
        }
    }

    /** {@code "K-LH:3, K-TTT:12"}: số đơn xếp vào từng kho; {@code null} nếu không xếp đơn nào. */
    private static String summary(Map<String, Long> byWarehouse) {
        if (byWarehouse.isEmpty()) {
            return null;
        }
        return byWarehouse.entrySet().stream()
                .map(e -> e.getKey() + ":" + e.getValue())
                .collect(Collectors.joining(", "));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
