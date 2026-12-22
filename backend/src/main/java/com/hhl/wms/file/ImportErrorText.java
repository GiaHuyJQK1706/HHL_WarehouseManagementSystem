package com.hhl.wms.file;

import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.validation.OrderFieldError;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Nội dung cột "Thông tin lỗi" (thiết kế 2.10.3): gom theo loại lỗi, mỗi loại ghi 1 lần kèm các cột
 * lỗi. Ví dụ {@code Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Thông tin không đúng định
 * dạng(Email BNH)}.
 */
final class ImportErrorText {

    /** Thứ tự loại lỗi do thiết kế quy định, không theo số mã (0011 đứng đầu). */
    private static final List<ErrorCode> ORDER =
            List.of(
                    ErrorCode.SYSS_0011,
                    ErrorCode.SYSS_0003,
                    ErrorCode.SYSS_0004,
                    ErrorCode.SYSS_0005,
                    ErrorCode.SYSS_0006,
                    ErrorCode.SYSS_0007);

    private ImportErrorText() {}

    /** {@code errors} đã theo thứ tự cột A → M, đúng như {@code OrderInputValidator} trả về. */
    static String of(List<OrderFieldError> errors) {
        return ORDER.stream()
                .filter(code -> errors.stream().anyMatch(e -> e.code() == code))
                .map(code -> code.message() + "(" + columns(errors, code) + ")")
                .collect(Collectors.joining("; "));
    }

    private static String columns(List<OrderFieldError> errors, ErrorCode code) {
        return errors.stream()
                .filter(e -> e.code() == code)
                .map(OrderFieldError::columnLabel)
                .collect(Collectors.joining(", "));
    }
}
