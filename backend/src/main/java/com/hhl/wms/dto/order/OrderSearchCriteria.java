package com.hhl.wms.dto.order;

import com.hhl.wms.common.Texts;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

/**
 * Query của API-04 {@code GET /api/orders}, bind từ query string (mảng lặp tham số {@code
 * statuses=0&statuses=3}). Message của constraint là mã SYSS (2.6.6).
 *
 * <p>Mã kho không tồn tại (SYSS-0005) cần tra DB nên kiểm ở service, không ở đây.
 */
public record OrderSearchCriteria(
        @Size(max = 15, message = "SYSS-0003") String orderCode,
        @Size(max = 11, message = "SYSS-0003") @Pattern(regexp = "^[0-9]*$", message = "SYSS-0004")
                String phone,
        List<
                        @NotNull(message = "SYSS-0005") @Min(value = 0, message = "SYSS-0005")
                        @Max(value = 4, message = "SYSS-0005") Integer>
                statuses,
        List<String> warehouseCodes,
        @Min(value = 1, message = "SYSS-0006") Integer page,
        Integer size) {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 10;
    public static final Set<Integer> ALLOWED_SIZES = Set.of(10, 20, 50);

    /**
     * Trim từ khóa trước khi các constraint chạy (C-04): {@code " 0912 "} là hợp lệ, chuỗi toàn
     * khoảng trắng coi như không lọc (F-02 bước 1).
     */
    public OrderSearchCriteria {
        orderCode = blankToNull(orderCode);
        phone = blankToNull(phone);
    }

    /** Chỉ cho 10 / 20 / 50 bản ghi/trang (A-05). Lỗi gắn vào field {@code size}. */
    @AssertTrue(message = "SYSS-0005")
    public boolean isSize() {
        return size == null || ALLOWED_SIZES.contains(size);
    }

    public int pageOrDefault() {
        return page == null ? DEFAULT_PAGE : page;
    }

    public int sizeOrDefault() {
        return size == null ? DEFAULT_SIZE : size;
    }

    private static String blankToNull(String s) {
        String trimmed = Texts.trim(s);
        return trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }
}
