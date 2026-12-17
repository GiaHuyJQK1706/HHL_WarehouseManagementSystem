package com.hhl.wms.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Response JSON chuẩn cho mọi API (AD-02, A-03): {@code { code, message, data, errors }}.
 *
 * <p>{@code errors} chỉ xuất hiện khi lỗi validate.
 */
public record ApiResponse<T>(
        String code,
        String message,
        T data,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FieldErrorItem> errors) {

    /** Một lỗi validate của 1 field, {@code field} là đường dẫn JSON (A-06). */
    public record FieldErrorItem(String field, String code, String message) {}

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(
                ErrorCode.SYSS_0001.code(), ErrorCode.SYSS_0001.message(), data, null);
    }

    public static ApiResponse<Void> error(ErrorCode code, String message) {
        return new ApiResponse<>(code.code(), message, null, null);
    }

    public static ApiResponse<Void> validation(List<FieldErrorItem> errors) {
        return new ApiResponse<>(
                ErrorCode.SYSS_0002.code(), ErrorCode.SYSS_0002.message(), null, errors);
    }
}
