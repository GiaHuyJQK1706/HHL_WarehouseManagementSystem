package com.hhl.wms.dto.label;

import com.hhl.wms.common.Texts;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * API-11 request. Danh sách giữ nguyên thứ tự và cả mã trùng, để {@code errors[].field} dạng {@code
 * orderCodes[i]} trỏ đúng vị trí client đã gửi; bỏ trùng là việc của {@code LabelService}.
 */
public record LabelRequest(@NotEmpty(message = "SYSS-0011") List<String> orderCodes) {

    /** Số đơn tối đa mỗi lần xuất (FR-07, NFR-03), đếm sau khi bỏ mã trùng. */
    public static final int MAX_ORDERS = 10;

    public LabelRequest {
        if (orderCodes != null) {
            orderCodes = orderCodes.stream().map(Texts::trim).toList();
        }
    }

    /** Lỗi gắn vào field {@code orderCodes}. Phần sau dấu {@code |} là tham số của SYSS-0010. */
    @AssertTrue(message = "SYSS-0010|" + MAX_ORDERS + " đơn hàng")
    public boolean isOrderCodes() {
        return orderCodes == null || orderCodes.stream().distinct().count() <= MAX_ORDERS;
    }
}
