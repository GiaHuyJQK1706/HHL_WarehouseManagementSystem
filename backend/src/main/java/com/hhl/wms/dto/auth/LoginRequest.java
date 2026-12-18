package com.hhl.wms.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/**
 * API-01 request. Message của constraint là mã SYSS (thiết kế 2.6.6).
 *
 * <p>Mật khẩu dùng {@code @NotEmpty} (không phải {@code @NotBlank}) và không trim: khoảng trắng là
 * ký tự hợp lệ của mật khẩu.
 */
public record LoginRequest(
        @NotBlank(message = "SYSS-0011") @Size(max = 50, message = "SYSS-0003") String username,
        @NotEmpty(message = "SYSS-0011") @Size(max = 100, message = "SYSS-0003") String password,
        @NotBlank(message = "SYSS-0011") @Size(max = 10, message = "SYSS-0003")
                String warehouseCode) {

    /** Username đã trim. */
    public String normalizedUsername() {
        return username.strip();
    }

    /** Mã kho đã trim và chuyển chữ hoa: {@code " k-md "} → {@code "K-MD"} (SCR-01 item 3). */
    public String normalizedWarehouseCode() {
        return warehouseCode.strip().toUpperCase(Locale.ROOT);
    }
}
