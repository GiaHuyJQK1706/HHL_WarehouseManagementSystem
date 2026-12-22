package com.hhl.wms.dto.order;

/** {@code data} của API-09 khi thành công. Lưu tất cả hoặc không, nên 2 số đếm luôn bằng nhau. */
public record ImportResult(
        int totalRows, int createdCount, String firstOrderCode, String lastOrderCode) {}
