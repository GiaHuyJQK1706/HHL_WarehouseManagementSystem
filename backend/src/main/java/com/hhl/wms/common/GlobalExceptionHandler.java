package com.hhl.wms.common;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Chuyển exception thành response chuẩn (thiết kế 2.6.3, 2.6.6).
 *
 * <p>Bean Validation dùng mã lỗi làm message, ví dụ {@code @NotBlank(message = "SYSS-0011")}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String UPLOAD_LIMIT = "5 MB";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldErrorItem> errors =
                ex.getBindingResult().getFieldErrors().stream().map(this::toItem).toList();
        return ResponseEntity.badRequest().body(ApiResponse.validation(errors));
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(ApiResponse.error(ex.getErrorCode(), ex.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadSize(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
                .body(
                        ApiResponse.error(
                                ErrorCode.SYSS_0010, ErrorCode.SYSS_0010.format(UPLOAD_LIMIT)));
    }

    /** Lỗi không mong muốn: ghi log đầy đủ, response không lộ chi tiết (NFR-08). */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return ResponseEntity.internalServerError()
                .body(ApiResponse.error(ErrorCode.SYSS_0002, ErrorCode.SYSS_0002.message()));
    }

    private FieldErrorItem toItem(FieldError fe) {
        ErrorCode code = ErrorCode.fromCode(fe.getDefaultMessage()).orElse(ErrorCode.SYSS_0005);
        return new FieldErrorItem(fe.getField(), code.code(), code.message());
    }
}
