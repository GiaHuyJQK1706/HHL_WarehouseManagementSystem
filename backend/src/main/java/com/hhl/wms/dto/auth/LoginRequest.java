package com.hhl.wms.dto.auth;

import com.hhl.wms.common.Texts;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/**
 * API-01 request. Message của constraint là mã SYSS (thiết kế 2.6.6).
 *
 * <p>Username và mã kho được chuẩn hóa ngay khi tạo record, nên {@code @Size} đếm độ dài sau khi
 * trim (C-04). Mật khẩu dùng {@code @NotEmpty} (không phải {@code @NotBlank}) và không trim: khoảng
 * trắng là ký tự hợp lệ của mật khẩu.
 */
public record LoginRequest(
        @NotBlank(message = "SYSS-0011") @Size(max = 50, message = "SYSS-0003") String username,
        @NotEmpty(message = "SYSS-0011") @Size(max = 100, message = "SYSS-0003") String password,
        @NotBlank(message = "SYSS-0011") @Size(max = 10, message = "SYSS-0003")
                String warehouseCode) {

    /** Trim; mã kho thêm chuyển chữ hoa: {@code " k-md "} → {@code "K-MD"} (SCR-01 item 3). */
    public LoginRequest {
        username = Texts.trim(username);
        warehouseCode =
                warehouseCode == null ? null : Texts.trim(warehouseCode).toUpperCase(Locale.ROOT);
    }
}
