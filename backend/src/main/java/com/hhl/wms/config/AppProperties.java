package com.hhl.wms.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình riêng của ứng dụng ({@code app.*}).
 *
 * <p>Kiểm tra cơ bản cho mọi profile. Kiểm tra chặt cho prod (AD-10, thiết kế 2.1.6) nằm ở {@link
 * ProdConfigValidator}.
 */
@Validated
@ConfigurationProperties("app")
public record AppProperties(@NotBlank String publicUrl, @Valid Jwt jwt) {

    /** Độ dài tối thiểu của khóa ký HS256 (byte). */
    public static final int MIN_JWT_SECRET_BYTES = 32;

    public record Jwt(@NotBlank String secret, long expiresInSeconds) {

        public byte[] secretBytes() {
            return secret.getBytes(StandardCharsets.UTF_8);
        }
    }
}
