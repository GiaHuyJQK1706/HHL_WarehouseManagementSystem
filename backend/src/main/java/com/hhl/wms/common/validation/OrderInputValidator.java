package com.hhl.wms.common.validation;

import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.Texts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Quy tắc validate 1 đơn hàng (thiết kế 2.5.4), dùng chung cho tạo đơn (API-05, qua {@link
 * ValidParty}) và import Excel (từng dòng) để 2 luồng cho kết quả giống hệt nhau.
 *
 * <p>Kiểm tra mọi field và trả tất cả lỗi (A-06, VAL-20); mỗi field tối đa 1 lỗi, theo thứ tự ưu
 * tiên ghi ở bảng 2.5.4: bắt buộc → định dạng → độ dài/giới hạn.
 *
 * <p>Lớp thuần (không Spring, không DB) để unit test trực tiếp.
 */
public final class OrderInputValidator {

    public static final int NAME_MAX = 50;
    public static final int ADDRESS_MAX = 200;
    public static final int PHONE_MAX = 11;
    public static final int EMAIL_MAX = 50;
    public static final int COORDINATE_MAX_SCALE = 15;

    private static final Pattern DIGITS = Pattern.compile("^[0-9]+$");

    /**
     * Dạng x@y.z: phần tên, @, tên miền có ít nhất 1 dấu chấm, không có khoảng trắng.
     *
     * <p>Phần lặp phải là {@code (?:…)++}: với {@code (…)+} Java so khớp đệ quy, chuỗi vài nghìn ký
     * tự (1 ô Excel chứa được 32.767) gây StackOverflowError và API trả 500 thay vì báo lỗi field.
     */
    private static final Pattern EMAIL =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)++$");

    /**
     * Số thập phân dùng dấu chấm, có thể có dấu; không nhận dạng khoa học (1e5), dấu phẩy hay
     * khoảng trắng. Tách nhóm: phần nguyên và phần lẻ.
     */
    private static final Pattern DECIMAL =
            Pattern.compile("^[+-]?(?<integer>[0-9]+)(?:\\.(?<fraction>[0-9]+))?$");

    /** Giới hạn lớn nhất là 180 nên phần nguyên hợp lệ có tối đa 3 chữ số. */
    private static final int COORDINATE_MAX_INTEGER_DIGITS = 3;

    private static final BigDecimal LAT_LIMIT = BigDecimal.valueOf(90);
    private static final BigDecimal LON_LIMIT = BigDecimal.valueOf(180);

    private OrderInputValidator() {}

    /** Validate cả NCC và BNH; lỗi NCC trước, BNH sau, theo thứ tự cột của file import. */
    public static List<OrderFieldError> validate(PartyInput supplier, PartyInput receiver) {
        List<OrderFieldError> errors = new ArrayList<>();
        addAll(errors, PartyRole.SUPPLIER, supplier);
        addAll(errors, PartyRole.RECEIVER, receiver);
        return errors;
    }

    /**
     * Validate 1 bên, trả {@code field → mã lỗi} theo thứ tự field (LinkedHashMap). Bên {@code
     * null} coi như mọi field trống.
     */
    public static Map<PartyField, ErrorCode> validateParty(PartyInput raw) {
        PartyInput in = raw == null ? new PartyInput(null, null, null, null, null, null) : raw;
        Map<PartyField, ErrorCode> errors = new LinkedHashMap<>();
        put(errors, PartyField.NAME, checkText(in.name(), NAME_MAX));
        put(errors, PartyField.ADDRESS, checkText(in.address(), ADDRESS_MAX));
        put(errors, PartyField.PHONE, checkPhone(in.phone()));
        put(errors, PartyField.EMAIL, checkEmail(in.email()));
        put(errors, PartyField.LATITUDE, checkCoordinate(in.latitude(), LAT_LIMIT));
        put(errors, PartyField.LONGITUDE, checkCoordinate(in.longitude(), LON_LIMIT));
        return errors;
    }

    static ErrorCode checkText(String value, int max) {
        String v = Texts.trim(value);
        if (v == null || v.isEmpty()) {
            return ErrorCode.SYSS_0011;
        }
        return length(v) > max ? ErrorCode.SYSS_0003 : null;
    }

    /** SĐT giữ dạng chuỗi để không mất số 0 đầu. */
    static ErrorCode checkPhone(String value) {
        String v = Texts.trim(value);
        if (v == null || v.isEmpty()) {
            return ErrorCode.SYSS_0011;
        }
        if (!DIGITS.matcher(v).matches()) {
            return ErrorCode.SYSS_0004;
        }
        return v.length() > PHONE_MAX ? ErrorCode.SYSS_0003 : null;
    }

    /** Email không bắt buộc: trống là hợp lệ. */
    static ErrorCode checkEmail(String value) {
        String v = Texts.trim(value);
        if (v == null || v.isEmpty()) {
            return null;
        }
        if (!EMAIL.matcher(v).matches()) {
            return ErrorCode.SYSS_0005;
        }
        return length(v) > EMAIL_MAX ? ErrorCode.SYSS_0003 : null;
    }

    /**
     * Vĩ độ (±90) / kinh độ (±180). So sánh bằng {@link BigDecimal} vì {@code double} làm tròn
     * {@code 90.000000000000001} thành {@code 90.0} và bỏ lọt lỗi SYSS-0007 (VAL-14).
     *
     * <p>Quá 15 chữ số thập phân: thiết kế chỉ ghi giới hạn mà không ghi mã lỗi, ở đây xếp vào
     * "không đúng định dạng" (SYSS-0005).
     */
    static ErrorCode checkCoordinate(String value, BigDecimal limit) {
        String v = Texts.trim(value);
        if (v == null || v.isEmpty()) {
            return ErrorCode.SYSS_0011;
        }
        Matcher m = DECIMAL.matcher(v);
        if (!m.matches()) {
            return ErrorCode.SYSS_0005;
        }
        String fraction = m.group("fraction");
        if (fraction != null && fraction.length() > COORDINATE_MAX_SCALE) {
            return ErrorCode.SYSS_0005;
        }
        // Chắc chắn vượt biên thì trả lỗi luôn: new BigDecimal() với chuỗi 1 triệu chữ số chạy hơn
        // 10 giây, 1 request cũng đủ chiếm hết 1 nhân CPU.
        String integer = m.group("integer").replaceFirst("^0+", "");
        if (integer.length() > COORDINATE_MAX_INTEGER_DIGITS) {
            return v.startsWith("-") ? ErrorCode.SYSS_0006 : ErrorCode.SYSS_0007;
        }
        BigDecimal number = new BigDecimal(v);
        if (number.compareTo(limit.negate()) < 0) {
            return ErrorCode.SYSS_0006;
        }
        return number.compareTo(limit) > 0 ? ErrorCode.SYSS_0007 : null;
    }

    /**
     * Đếm theo code point cho khớp VARCHAR(n) của PostgreSQL; {@code String.length()} đếm UTF-16
     * nên ký tự ngoài BMP (emoji) bị tính 2.
     */
    private static int length(String s) {
        return s.codePointCount(0, s.length());
    }

    private static void addAll(List<OrderFieldError> out, PartyRole role, PartyInput in) {
        validateParty(in).forEach((field, code) -> out.add(new OrderFieldError(role, field, code)));
    }

    private static void put(Map<PartyField, ErrorCode> errors, PartyField field, ErrorCode code) {
        if (code != null) {
            errors.put(field, code);
        }
    }
}
