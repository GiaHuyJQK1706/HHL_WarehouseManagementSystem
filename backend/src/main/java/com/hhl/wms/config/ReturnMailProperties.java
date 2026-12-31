package com.hhl.wms.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình mail hoàn hàng ({@code wms.mail.*}, thiết kế 2.9.2). Máy chủ SMTP cấu hình ở {@code
 * spring.mail.*}.
 *
 * @param from người gửi, dạng {@code "WMS <no-reply@wms.local>"}
 * @param smtpDownThreshold số lần liên tiếp không dùng được SMTP thì ngừng gửi trong lượt
 */
@Validated
@ConfigurationProperties("wms.mail")
public record ReturnMailProperties(@NotBlank String from, @Min(1) int smtpDownThreshold) {}
