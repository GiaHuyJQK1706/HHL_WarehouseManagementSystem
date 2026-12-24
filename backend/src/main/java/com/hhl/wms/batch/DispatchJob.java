package com.hhl.wms.batch;

import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.service.DispatchService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * BATCH-01: tự điều phối đơn mỗi 20 phút (phút 00, 20, 40 giờ VN). Tắt bằng {@code
 * wms.batch.dispatch.enabled=false}; nút điều phối thủ công vẫn dùng được.
 *
 * <p>Lượt lỗi đã ghi {@code batch_log} FAILED; exception ném ra được Spring ghi log ERROR và lịch
 * vẫn chạy tiếp, lượt sau chính là lần thử lại (thiết kế 2.8.6).
 */
@Component
// Đặt ở class: @ConditionalOnProperty không có tác dụng trên method @Scheduled.
@ConditionalOnProperty(prefix = "wms.batch.dispatch", name = "enabled", havingValue = "true")
public class DispatchJob {

    private final DispatchService dispatchService;

    public DispatchJob(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @Scheduled(cron = "${wms.batch.dispatch.cron}", zone = "${wms.batch.dispatch.zone}")
    public void run() {
        dispatchService.run(TriggerType.SCHEDULE, HistoryEntry.SYSTEM);
    }
}
