package com.hhl.wms.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Response JSON chuẩn cho mọi API (AD-02, A-03): {@code { code, message, data, errors }}.
 *
 * <p>{@code errors} chỉ xuất hiện khi lỗi validate, hoặc lỗi nghiệp vụ cần nêu đích danh phần tử
 * (API-11); danh sách rỗng/null không được ghi ra JSON.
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
        return error(code, message, null);
    }

    /** Lỗi nghiệp vụ kèm chi tiết, ví dụ 409 SYSS-0014 liệt kê mã đơn (API-11). */
    public static ApiResponse<Void> error(
            ErrorCode code, String message, List<FieldErrorItem> errors) {
        return new ApiResponse<>(code.code(), message, null, errors);
    }

    public static ApiResponse<Void> validation(List<FieldErrorItem> errors) {
        return new ApiResponse<>(
                ErrorCode.SYSS_0002.code(), ErrorCode.SYSS_0002.message(), null, errors);
    }
}
