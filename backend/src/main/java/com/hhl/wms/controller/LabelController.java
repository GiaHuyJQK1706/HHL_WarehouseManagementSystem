package com.hhl.wms.controller;

import com.hhl.wms.dto.label.LabelFile;
import com.hhl.wms.dto.label.LabelRequest;
import com.hhl.wms.service.LabelService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API-11 xuất nhãn (5.9). */
@RestController
@RequestMapping("/api/labels")
public class LabelController {

    private final LabelService labelService;

    public LabelController(LabelService labelService) {
        this.labelService = labelService;
    }

    /**
     * Trả file {@code Labels_yyyyMMdd.xlsx}. Lỗi vẫn là JSON chuẩn: 400 danh sách rỗng hoặc quá 10
     * đơn, 404 SYSS-1100, 409 SYSS-0014; khi đó không xuất đơn nào.
     */
    @PostMapping
    public ResponseEntity<byte[]> export(@Valid @RequestBody LabelRequest request) {
        LabelFile file = labelService.export(request.orderCodes());
        return ExcelResponse.attachment(HttpStatus.OK, file.fileName()).body(file.content());
    }
}
