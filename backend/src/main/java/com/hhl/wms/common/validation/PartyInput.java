package com.hhl.wms.common.validation;

import com.hhl.wms.common.Texts;

/**
 * Dữ liệu thô của 1 bên (NCC hoặc BNH) dạng chuỗi.
 *
 * <p>Để chuỗi cho cả 2 nguồn: ô Excel đọc bằng {@code DataFormatter}, còn JSON thì vĩ độ/kinh độ
 * cũng nhận về chuỗi. Nhờ vậy "abc", số quá 15 chữ số thập phân hay {@code -90.000000000000001}
 * được kiểm tra chính xác, không bị làm tròn như khi parse sang {@code double}.
 */
public record PartyInput(
        String name,
        String address,
        String phone,
        String email,
        String latitude,
        String longitude) {

    /**
     * Bản đã chuẩn hóa để lưu DB: trim mọi field, email trống thành {@code null}. Validator đánh
     * giá trên giá trị đã trim, nên service phải lưu bản này để độ dài khớp với lúc kiểm tra.
     */
    public PartyInput normalized() {
        String mail = Texts.trim(email);
        return new PartyInput(
                Texts.trim(name),
                Texts.trim(address),
                Texts.trim(phone),
                mail == null || mail.isEmpty() ? null : mail,
                Texts.trim(latitude),
                Texts.trim(longitude));
    }
}
