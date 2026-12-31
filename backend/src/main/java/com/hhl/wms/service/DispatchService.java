package com.hhl.wms.service;

import com.hhl.wms.batch.BatchJob;
import com.hhl.wms.batch.BatchLogService.Counts;
import com.hhl.wms.batch.BatchRunner;
import com.hhl.wms.batch.BatchRunner.Limits;
import com.hhl.wms.batch.BatchRunner.Trigger;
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
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * F-05 Điều phối đơn: xếp đơn mới về kho gần bên nhận nhất còn chỗ. Dùng chung cho BATCH-01 và nút
 * thủ công (API-10), chung 1 khóa nên mỗi lúc chỉ 1 lượt chạy (BR-08).
 *
 * <p>Mỗi lượt là 1 transaction (gọi là T1): đơn, lịch sử và số chỗ kho cùng thành công hoặc cùng
 * rollback. Khóa lượt, T1 và {@code batch_log} do {@link BatchRunner} lo.
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private final DispatchRepository repository;
    private final WarehouseCapacityService capacity;
    private final OrderHistoryWriter historyWriter;
    private final BatchRunner batch;
    private final DispatchProperties props;
    private final Clock clock;

    public DispatchService(
            DispatchRepository repository,
            WarehouseCapacityService capacity,
            OrderHistoryWriter historyWriter,
            BatchRunner batch,
            DispatchProperties props,
            Clock clock) {
        this.repository = repository;
        this.capacity = capacity;
        this.historyWriter = historyWriter;
        this.batch = batch;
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
        return batch.run(
                        new Trigger(BatchJob.DISPATCH, trigger, performer, runAt),
                        new Limits(props.lockKey(), props.lockTimeout(), props.statementTimeout()),
                        () -> dispatch(performer, runAt))
                .map(run -> recordSuccess(run.logId(), trigger, performer, runAt, run.result()));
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
        batch.succeed(
                BatchJob.DISPATCH,
                logId,
                finishedAt,
                new Counts(total, assigned, skipped, 0),
                byWarehouse.isEmpty() ? null : BatchRunner.describe(byWarehouse));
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

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
