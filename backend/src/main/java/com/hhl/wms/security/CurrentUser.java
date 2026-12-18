package com.hhl.wms.security;

/**
 * Người dùng của request hiện tại, dựng từ claim JWT (thiết kế 2.11.4). Lấy ở controller bằng
 * {@code @AuthenticationPrincipal CurrentUser user}.
 *
 * @param warehouseCode kho làm việc chọn lúc đăng nhập (claim {@code wh}); chỉ dùng làm bộ lọc mặc
 *     định, không giới hạn dữ liệu (PQ-03)
 */
public record CurrentUser(long userId, String username, String warehouseCode) {}
