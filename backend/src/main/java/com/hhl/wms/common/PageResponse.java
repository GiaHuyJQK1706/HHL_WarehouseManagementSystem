package com.hhl.wms.common;

import java.util.List;

/**
 * {@code data} của API danh sách (A-05): {@code { items, page, size, totalItems, totalPages }}.
 *
 * <p>{@code page} bắt đầu từ 1 (khác Spring Data bắt đầu từ 0).
 */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long totalItems) {
        if (page < 1 || size < 1) {
            throw new IllegalArgumentException("page and size must be >= 1");
        }
        // Làm tròn lên: 0 bản ghi → 0 trang, 10 bản ghi / size 10 → 1 trang, 11 → 2 trang.
        int totalPages = (int) ((totalItems + size - 1) / size);
        return new PageResponse<>(List.copyOf(items), page, size, totalItems, totalPages);
    }
}
