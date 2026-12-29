package com.hhl.wms.common;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Lỗi nghiệp vụ có mã SYSS và HTTP status, được {@link GlobalExceptionHandler} chuyển thành
 * response chuẩn.
 *
 * <p>Có thể kèm {@code errors[]} cho lỗi nghiệp vụ nêu đích danh từng phần tử, ví dụ API-11: 409
 * SYSS-0014 với {@code errors[]} liệt kê các mã đơn sai trạng thái (Q-11, Q-15).
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final HttpStatus status;
    private final List<FieldErrorItem> errors;

    public BusinessException(ErrorCode errorCode, HttpStatus status) {
        this(errorCode, status, errorCode.message());
    }

    public BusinessException(ErrorCode errorCode, HttpStatus status, String message) {
        this(errorCode, status, message, List.of());
    }

    public BusinessException(
            ErrorCode errorCode, HttpStatus status, String message, List<FieldErrorItem> errors) {
        super(message);
        this.errorCode = errorCode;
        this.status = status;
        this.errors = List.copyOf(errors);
    }

    /** Thêm chi tiết {@code errors[]} vào lỗi nghiệp vụ, giữ nguyên mã, HTTP status và message. */
    public BusinessException withErrors(List<FieldErrorItem> details) {
        return new BusinessException(errorCode, status, getMessage(), details);
    }

    /** SYSS-0010 có tham số, ví dụ {@code limitExceeded("10 đơn hàng")}. */
    public static BusinessException limitExceeded(String limit) {
        return new BusinessException(
                ErrorCode.SYSS_0010, HttpStatus.BAD_REQUEST, ErrorCode.SYSS_0010.format(limit));
    }

    /** 404 SYSS-1100: mã đơn sai định dạng hoặc không có trong DB (API-06, API-07, API-11). */
    public static BusinessException orderNotFound() {
        return new BusinessException(ErrorCode.SYSS_1100, HttpStatus.NOT_FOUND);
    }

    /** 409 SYSS-1101: trạng thái đơn không cho phép thao tác (FR-08). */
    public static BusinessException invalidOrderStatus() {
        return new BusinessException(ErrorCode.SYSS_1101, HttpStatus.CONFLICT);
    }

    /** 409 SYSS-0014: đơn không ở trạng thái 1 hoặc 3 nên không được in nhãn (FR-07, Q-15). */
    public static BusinessException labelNotAllowed() {
        return new BusinessException(ErrorCode.SYSS_0014, HttpStatus.CONFLICT);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public List<FieldErrorItem> getErrors() {
        return errors;
    }
}
