package com.hhl.wms.controller;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.security.CurrentUser;
import com.hhl.wms.service.ImportOutcome;
import com.hhl.wms.service.ImportService;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Import đơn từ Excel: API-08 file mẫu, API-09 import (5.5). */
@RestController
@RequestMapping("/api/orders/import")
public class ImportController {

    private static final String TEMPLATE = "INB_ImportData.xlsx";

    private final ImportService importService;

    public ImportController(ImportService importService) {
        this.importService = importService;
    }

    /** API-08: trả nguyên file mẫu. */
    @GetMapping("/template")
    public ResponseEntity<Resource> template() {
        return ExcelResponse.attachment(HttpStatus.OK, TEMPLATE)
                .body(new ClassPathResource("templates/excel/" + TEMPLATE));
    }

    /**
     * API-09. Lưu hết → 200 JSON. Có dòng lỗi → 422 và body là file lỗi; header {@code X-*} cho FE
     * biết số dòng lỗi mà không phải đọc file.
     *
     * <p>Thiếu part {@code file} và file quá 5 MB do Spring chặn trước, {@code
     * GlobalExceptionHandler} trả SYSS-0011 / SYSS-0010.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importOrders(
            @RequestPart("file") MultipartFile file, @AuthenticationPrincipal CurrentUser user)
            throws IOException {
        checkFile(file);
        ImportOutcome outcome;
        try (InputStream in = file.getInputStream()) {
            outcome = importService.importOrders(in, user.username());
        }
        return switch (outcome) {
            case ImportOutcome.Saved saved -> ResponseEntity.ok(ApiResponse.ok(saved.result()));
            case ImportOutcome.Rejected rejected ->
                    ExcelResponse.attachment(HttpStatus.UNPROCESSABLE_CONTENT, rejected.fileName())
                            .header("X-Result-Code", ErrorCode.SYSS_0002.code())
                            .header("X-Total-Rows", String.valueOf(rejected.totalRows()))
                            .header("X-Error-Rows", String.valueOf(rejected.errorRows()))
                            .body(rejected.file());
        };
    }

    private static void checkFile(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            // Form HTML gửi part rỗng, không tên khi người dùng chưa chọn file.
            throw new BusinessException(ErrorCode.SYSS_0002, HttpStatus.BAD_REQUEST)
                    .withErrors(
                            List.of(
                                    new FieldErrorItem(
                                            "file",
                                            ErrorCode.SYSS_0011.code(),
                                            ErrorCode.SYSS_0011.message())));
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new BusinessException(ErrorCode.SYSS_0012, HttpStatus.BAD_REQUEST);
        }
    }
}
