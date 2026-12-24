package com.hhl.wms.common;

import java.util.Arrays;
import java.util.Optional;

/**
 * Bảng mã trả về dùng trong API (thiết kế 2.6.3). SYSS-0011, 0012, 0013 là mã bổ sung theo Q-07;
 * SYSS-0014 (xuất nhãn) theo Q-15, SYSS-1101 chỉ dùng cho Xác nhận giao.
 *
 * <p>SYSS-0010 nhận tham số, ví dụ {@code format("15 ngày")} → "Giá trị vượt quá quy định 15 ngày".
 */
public enum ErrorCode {
    SYSS_0001("SYSS-0001", "Thành công"),
    SYSS_0002("SYSS-0002", "Thất bại"),
    SYSS_0003("SYSS-0003", "Chuỗi vượt quá số ký tự"),
    SYSS_0004("SYSS-0004", "Chuỗi chỉ bao gồm số"),
    SYSS_0005("SYSS-0005", "Thông tin không đúng định dạng"),
    SYSS_0006("SYSS-0006", "Số nhỏ hơn giá trị tối thiểu"),
    SYSS_0007("SYSS-0007", "Số vượt quá giá trị tối đa"),
    SYSS_0008("SYSS-0008", "Thiếu thông tin thời gian bắt đầu"),
    SYSS_0009("SYSS-0009", "Thiếu thông tin thời gian kết thúc"),
    SYSS_0010("SYSS-0010", "Giá trị vượt quá quy định %s"),
    SYSS_0011("SYSS-0011", "Thông tin bắt buộc nhập"),
    SYSS_0012("SYSS-0012", "File không đúng định dạng/mẫu"),
    SYSS_0013("SYSS-0013", "Thời gian bắt đầu lớn hơn thời gian kết thúc"),
    SYSS_0014("SYSS-0014", "Đơn hàng không ở trạng thái cho phép xuất nhãn"),
    SYSS_1100("SYSS-1100", "Đơn hàng không tồn tại trong hệ thống"),
    SYSS_1101("SYSS-1101", "Đơn hàng không ở trạng thái xác nhận"),
    SYSS_2000("SYSS-2000", "Tên tài khoản không tồn tại trong hệ thống"),
    SYSS_2001("SYSS-2001", "Thông tin đăng nhập chưa chính xác");

    private final String code;
    private final String template;

    ErrorCode(String code, String template) {
        this.code = code;
        this.template = template;
    }

    public String code() {
        return code;
    }

    /** Message không tham số. Với SYSS-0010 bỏ phần {@code %s}. */
    public String message() {
        return template.replace(" %s", "");
    }

    /** Message có tham số (chỉ SYSS-0010 dùng). */
    public String format(String arg) {
        return template.contains("%s") ? String.format(template, arg) : template;
    }

    /** Tìm theo mã chuỗi, ví dụ message của Bean Validation {@code "SYSS-0011"}. */
    public static Optional<ErrorCode> fromCode(String code) {
        return Arrays.stream(values()).filter(e -> e.code.equals(code)).findFirst();
    }
}
