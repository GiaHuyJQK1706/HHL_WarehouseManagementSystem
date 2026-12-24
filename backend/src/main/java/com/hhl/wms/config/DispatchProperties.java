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
 * Cấu hình BATCH-01 ({@code wms.batch.dispatch.*}, thiết kế 2.8.2). {@code enabled}, {@code cron},
 * {@code zone} do {@code DispatchJob} đọc trực tiếp.
 *
 * @param batchSize số đơn tối đa mỗi lượt; BR-01 chặn trên 100
 * @param lockTimeout chờ khóa dòng tối đa; phải &gt; 0 vì PostgreSQL hiểu 0 là chờ vô hạn
 */
@Validated
@ConfigurationProperties("wms.batch.dispatch")
public record DispatchProperties(
        @Min(1) @Max(100) int batchSize,
        @NotBlank String lockKey,
        @NotNull @DurationMin(millis = 1) Duration lockTimeout,
        @NotNull @DurationMin(millis = 1) Duration statementTimeout) {}
