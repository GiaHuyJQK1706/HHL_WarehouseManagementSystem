package com.hhl.wms.controller;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Header chung của response trả file {@code .xlsx} (quy ước A-04). */
final class ExcelResponse {

    static final MediaType XLSX =
            MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private ExcelResponse() {}

    static ResponseEntity.BodyBuilder attachment(HttpStatus status, String fileName) {
        return ResponseEntity.status(status)
                .contentType(XLSX)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString());
    }
}
