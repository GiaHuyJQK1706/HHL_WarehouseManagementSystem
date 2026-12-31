package com.hhl.wms.service;

import com.hhl.wms.batch.BatchJob;
import com.hhl.wms.batch.BatchLogService.Counts;
import com.hhl.wms.batch.BatchRunner;
import com.hhl.wms.batch.BatchRunner.Limits;
import com.hhl.wms.batch.BatchRunner.Trigger;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.config.ReturnProperties;
import com.hhl.wms.repository.ReturnRepository;
import com.hhl.wms.service.mail.ReturnMailSender;
import com.hhl.wms.service.mail.ReturnedOrder;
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
 * F-09 Hoàn hàng (BATCH-02): đơn giao thất bại từ 3 lần chuyển sang Hoàn hàng, trả chỗ cho kho rồi
 * gửi mail cho BNH và NCC.
 *
 * <p>Mỗi lượt gồm 2 pha (thiết kế 2.9.3):
 *
 * <ol>
 *   <li>T1: đơn, lịch sử và số chỗ kho cùng thành công hoặc cùng rollback.
 *   <li>Gửi mail, sau khi T1 đã commit. Mail không thu hồi được nên chỉ gửi khi đơn chắc chắn đã là
 *       Hoàn hàng (NFR-07); và mail chậm cũng không giữ khóa đơn, khóa kho.
 * </ol>
 *
 * <p>Đánh đổi: BE dừng giữa pha 2 thì các mail còn lại không được gửi (E-08).
 */
@Service
public class ReturnService {

    private static final Logger log = LoggerFactory.getLogger(ReturnService.class);

    /** Kết quả 1 lượt: số đơn đã hoàn và kết quả gửi mail. */
    public record ReturnResult(int returned, ReturnMailSender.Summary mail) {}

    private final ReturnRepository repository;
    private final WarehouseCapacityService capacity;
    private final OrderHistoryWriter historyWriter;
    private final BatchRunner batch;
    private final ReturnMailSender mailSender;
    private final ReturnProperties props;
    private final Clock clock;

    public ReturnService(
            ReturnRepository repository,
            WarehouseCapacityService capacity,
            OrderHistoryWriter historyWriter,
            BatchRunner batch,
            ReturnMailSender mailSender,
            ReturnProperties props,
            Clock clock) {
        this.repository = repository;
        this.capacity = capacity;
        this.historyWriter = historyWriter;
        this.batch = batch;
        this.mailSender = mailSender;
        this.props = props;
        this.clock = clock;
    }

    /**
     * Chạy 1 lượt hoàn hàng. Không gọi trong transaction có sẵn: khi đó T1 chưa commit mà mail đã
     * gửi.
     *
     * @return kết quả lượt; rỗng nếu lượt khác đang chạy (đã ghi batch_log SKIPPED)
     */
    public Optional<ReturnResult> run(TriggerType trigger, String performer) {
        // Lấy giờ 1 lần: returned_at, lịch sử và started_at của cả lượt phải bằng nhau.
        OffsetDateTime runAt = now();
        return batch.run(
                        new Trigger(BatchJob.RETURN, trigger, performer, runAt),
                        new Limits(props.lockKey(), props.lockTimeout(), props.statementTimeout()),
                        () -> returnOrders(performer, runAt))
                .map(run -> sendMails(run.logId(), trigger, runAt, run.result()));
    }

    /** Pha 1, trong T1 (thiết kế 2.9.3 bước 1–5). Thứ tự khóa: advisory → đơn → kho. */
    private List<ReturnedOrder> returnOrders(String performer, OffsetDateTime runAt) {
        List<ReturnedOrder> orders =
                repository.lockOverdueOrders(props.minFailCount(), runAt, props.batchSize());
        if (orders.isEmpty()) {
            return orders;
        }
        repository.markReturned(orders, runAt);
        historyWriter.writeAll(
                orders.stream()
                        .map(o -> HistoryEntry.returned(o.id(), o.warehouseId(), performer, runAt))
                        .toList());
        // Khóa kho sau cùng và theo id tăng dần (TreeMap) để không chờ chéo với điều phối.
        orders.stream()
                .collect(
                        Collectors.groupingBy(
                                ReturnedOrder::warehouseId,
                                TreeMap::new,
                                Collectors.summingInt(o -> 1)))
                .forEach((warehouseId, n) -> capacity.release(warehouseId, n, runAt));
        return orders;
    }

    /** Pha 2, sau khi T1 commit (bước 7–9): gửi mail rồi ghi kết quả lượt. */
    private ReturnResult sendMails(
            long logId, TriggerType trigger, OffsetDateTime runAt, List<ReturnedOrder> orders) {
        OffsetDateTime committedAt = now();
        Map<String, Long> byWarehouse =
                orders.stream()
                        .collect(
                                Collectors.groupingBy(
                                        ReturnedOrder::warehouseCode,
                                        TreeMap::new,
                                        Collectors.counting()));
        log.info(
                "[RETURN] id={} trigger={} returned={} warehouses={} txTook={}ms",
                logId,
                trigger,
                orders.size(),
                byWarehouse,
                Duration.between(runAt, committedAt).toMillis());

        ReturnMailSender.Summary mail = mailSender.sendAll(orders);

        OffsetDateTime finishedAt = now();
        batch.succeed(
                BatchJob.RETURN,
                logId,
                finishedAt,
                new Counts(orders.size(), orders.size(), mail.skipped(), mail.failed()),
                summary(mail, byWarehouse));
        log.info(
                "[RETURN] id={} mail sent={} skipped={} failed={} took={}ms",
                logId,
                mail.sent(),
                mail.skipped(),
                mail.failed(),
                Duration.between(committedAt, finishedAt).toMillis());
        return new ReturnResult(orders.size(), mail);
    }

    /** {@code "mail sent=5 skipped=1 failed=0; K-LH:1, K-TTT:2"}; null nếu không có đơn. */
    private static String summary(ReturnMailSender.Summary mail, Map<String, Long> byWarehouse) {
        if (byWarehouse.isEmpty()) {
            return null;
        }
        return "mail sent=%d skipped=%d failed=%d; %s"
                .formatted(
                        mail.sent(),
                        mail.skipped(),
                        mail.failed(),
                        BatchRunner.describe(byWarehouse));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
