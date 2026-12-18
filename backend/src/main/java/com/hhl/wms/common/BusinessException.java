package com.hhl.wms.common;

import org.springframework.http.HttpStatus;

/**
 * Lỗi nghiệp vụ có mã SYSS và HTTP status, được {@link GlobalExceptionHandler} chuyển thành
 * response chuẩn.
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final HttpStatus status;

    public BusinessException(ErrorCode errorCode, HttpStatus status) {
        this(errorCode, status, errorCode.message());
    }

    public BusinessException(ErrorCode errorCode, HttpStatus status, String message) {
        super(message);
        this.errorCode = errorCode;
        this.status = status;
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

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
