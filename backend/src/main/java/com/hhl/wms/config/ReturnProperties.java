package com.hhl.wms.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình BATCH-02 ({@code wms.batch.return.*}, thiết kế 2.9.2). {@code enabled}, {@code cron},
 * {@code zone} do {@code ReturnJob} đọc trực tiếp.
 *
 * @param batchSize số đơn tối đa mỗi lượt; NFR-03 chặn trên 100
 * @param minFailCount số lần giao thất bại để hoàn hàng; FR-09 quy định từ 3, index {@code
 *     ix_orders_batch_return} cũng chỉ chứa đơn từ 3 lần
 * @param lockTimeout chờ khóa dòng tối đa; phải &gt; 0 vì PostgreSQL hiểu 0 là chờ vô hạn
 */
@Validated
@ConfigurationProperties("wms.batch.return")
public record ReturnProperties(
        @Min(1) @Max(100) int batchSize,
        @Min(3) int minFailCount,
        @NotBlank String lockKey,
        @NotNull @DurationMin(millis = 1) Duration lockTimeout,
        @NotNull @DurationMin(millis = 1) Duration statementTimeout) {}
