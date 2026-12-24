package com.hhl.wms.common;

/** Xử lý chuỗi người dùng nhập, dùng chung cho API và import. */
public final class Texts {

    /** U+FEFF: ký tự BOM, có thể dính vào chuỗi copy từ file khác. */
    private static final int BOM = 0xFEFF;

    private Texts() {}

    /**
     * Bỏ khoảng trắng 2 đầu (C-04), {@code null} giữ nguyên.
     *
     * <p>Khác {@link String#strip()}: bỏ cả khoảng trắng không ngắt (U+00A0), thường dính vào khi
     * copy từ web sang Excel. Nhờ vậy kết quả giống {@code trim()} của JavaScript ở FE: SĐT kèm
     * U+00A0 không bị báo sai, còn ô chỉ có U+00A0 được coi là trống.
     */
    public static String trim(String s) {
        if (s == null) {
            return null;
        }
        int from = 0;
        int to = s.length();
        while (from < to && isSpace(s.charAt(from))) {
            from++;
        }
        while (to > from && isSpace(s.charAt(to - 1))) {
            to--;
        }
        return s.substring(from, to);
    }

    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == BOM;
    }
}
