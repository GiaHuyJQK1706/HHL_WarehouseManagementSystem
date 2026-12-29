package com.hhl.wms.common;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import tools.jackson.core.JacksonException;

/**
 * Chuyển exception thành response chuẩn (thiết kế 2.6.3, 2.6.6).
 *
 * <p>Bean Validation dùng mã lỗi làm message, ví dụ {@code @NotBlank(message = "SYSS-0011")}. Mọi
 * lỗi input đều trả 400 SYSS-0002 kèm {@code errors[]} để FE gắn lỗi dưới từng field (A-06).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String UPLOAD_LIMIT = "5 MB";

    /** SQLState PostgreSQL: character_not_in_repertoire. */
    private static final String INVALID_BYTE_SEQUENCE = "22021";

    /** Body {@code @Valid} sai: trả tất cả lỗi, field là đường dẫn JSON (vd. supplier.phone). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldErrorItem> errors =
                ex.getBindingResult().getFieldErrors().stream().map(this::toItem).toList();
        return validation(errors);
    }

    /**
     * {@code @RequestParam}/{@code @PathVariable} có constraint (method validation của Spring
     * 6.1+), ví dụ {@code @Size(max = 10, message = "SYSS-0010") List<String> warehouseCodes}.
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(
            HandlerMethodValidationException ex) {
        List<FieldErrorItem> errors =
                ex.getParameterValidationResults().stream()
                        .flatMap(r ->
                                r.getResolvableErrors().stream()
                                        .map(e ->
                                                item(r.getMethodParameter().getParameterName(), e)))
                        .toList();
        return validation(errors);
    }

    /** Thiếu query param bắt buộc → SYSS-0011 cho đúng param đó. */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(
            MissingServletRequestParameterException ex) {
        return validation(List.of(item(ex.getParameterName(), ErrorCode.SYSS_0011)));
    }

    /** Import không có part {@code file} → SYSS-0011 (thiết kế 2.7.4 bước 1). */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingPart(
            MissingServletRequestPartException ex) {
        return validation(List.of(item(ex.getRequestPartName(), ErrorCode.SYSS_0011)));
    }

    /** Query/path sai kiểu (vd. {@code page=abc}) → SYSS-0005 cho param đó. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {
        return validation(List.of(item(ex.getName(), ErrorCode.SYSS_0005)));
    }

    /**
     * Body không đọc được. Nếu Jackson biết field nào sai kiểu (vd. {@code "status": "abc"}) thì
     * trả lỗi SYSS-0005 cho field đó; còn JSON hỏng hoàn toàn thì trả SYSS-0005 không kèm field.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        if (ex.getCause() instanceof JacksonException je && !je.getPath().isEmpty()) {
            return validation(List.of(item(jsonPath(je), ErrorCode.SYSS_0005)));
        }
        return ResponseEntity.badRequest()
                .body(ApiResponse.error(ErrorCode.SYSS_0005, ErrorCode.SYSS_0005.message()));
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(ApiResponse.error(ex.getErrorCode(), ex.getMessage(), ex.getErrors()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadSize(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
                .body(
                        ApiResponse.error(
                                ErrorCode.SYSS_0010, ErrorCode.SYSS_0010.format(UPLOAD_LIMIT)));
    }

    /**
     * Lỗi còn lại. Exception chuẩn của Spring MVC (404 không có route, 405 sai method, 415…) cài
     * {@link ErrorResponse} nên giữ đúng HTTP status của nó; lỗi thật sự không mong muốn thì log
     * đầy đủ và trả 500, response không lộ chi tiết (NFR-08).
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        if (isInvalidCharacter(ex)) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error(ErrorCode.SYSS_0005, ErrorCode.SYSS_0005.message()));
        }
        HttpStatusCode status = HttpStatus.INTERNAL_SERVER_ERROR;
        if (ex instanceof ErrorResponse er) {
            status = er.getStatusCode();
            log.debug("Request rejected: {}", ex.getMessage());
        } else {
            log.error("Unexpected error", ex);
        }
        return ResponseEntity.status(status)
                .body(ApiResponse.error(ErrorCode.SYSS_0002, ErrorCode.SYSS_0002.message()));
    }

    /**
     * Input có ký tự PostgreSQL không lưu được (U+0000): lỗi của client, không phải lỗi hệ thống.
     */
    private static boolean isInvalidCharacter(Exception ex) {
        return NestedExceptionUtils.getMostSpecificCause(ex) instanceof SQLException sql
                && INVALID_BYTE_SEQUENCE.equals(sql.getSQLState());
    }

    private static ResponseEntity<ApiResponse<Void>> validation(List<FieldErrorItem> errors) {
        return ResponseEntity.badRequest().body(ApiResponse.validation(errors));
    }

    private FieldErrorItem toItem(FieldError fe) {
        return item(fe.getField(), fe);
    }

    /**
     * Message của constraint là mã lỗi, có thể kèm tham số sau dấu {@code |} (C-03): {@code
     * "SYSS-0010|10 đơn hàng"}. Message lạ (constraint quên đặt mã) quy về SYSS-0005.
     */
    private static FieldErrorItem item(String field, MessageSourceResolvable error) {
        String[] parts = String.valueOf(error.getDefaultMessage()).split("\\|", 2);
        ErrorCode code = ErrorCode.fromCode(parts[0]).orElse(ErrorCode.SYSS_0005);
        return parts.length == 1
                ? item(field, code)
                : new FieldErrorItem(field, code.code(), code.format(parts[1]));
    }

    private static FieldErrorItem item(String field, ErrorCode code) {
        return new FieldErrorItem(field, code.code(), code.message());
    }

    /** Đường dẫn Jackson → dạng JSON path ngắn: {@code supplier.latitude}, {@code items[2].qty}. */
    private static String jsonPath(JacksonException ex) {
        return ex.getPath().stream()
                .map(r ->
                        r.getPropertyName() != null
                                ? "." + r.getPropertyName()
                                : "[" + r.getIndex() + "]")
                .collect(Collectors.joining())
                .replaceFirst("^\\.", "");
    }
}
