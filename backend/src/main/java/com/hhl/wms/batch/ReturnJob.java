package com.hhl.wms.batch;

import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.service.ReturnService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * BATCH-02: tự hoàn hàng mỗi giờ từ 10:00 đến 22:00 giờ VN, gồm cả lượt 22:00 (Q-08). Tắt bằng
 * {@code wms.batch.return.enabled=false}.
 *
 * <p>Lượt lỗi đã ghi {@code batch_log} FAILED; exception ném ra được Spring ghi log ERROR và lịch
 * vẫn chạy tiếp, lượt sau xử lý lại các đơn đó (thiết kế 2.9.6).
 */
@Component
// Đặt ở class: @ConditionalOnProperty không có tác dụng trên method @Scheduled.
@ConditionalOnProperty(prefix = "wms.batch.return", name = "enabled", havingValue = "true")
public class ReturnJob {

    private final ReturnService returnService;

    public ReturnJob(ReturnService returnService) {
        this.returnService = returnService;
    }

    @Scheduled(cron = "${wms.batch.return.cron}", zone = "${wms.batch.return.zone}")
    public void run() {
        returnService.run(TriggerType.SCHEDULE, HistoryEntry.SYSTEM);
    }
}
