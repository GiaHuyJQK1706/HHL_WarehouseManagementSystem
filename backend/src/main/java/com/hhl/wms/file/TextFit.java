package com.hhl.wms.file;

import java.text.Normalizer;

/**
 * Ước lượng chiều cao của đoạn chữ Arial khi Excel tự xuống dòng trong ô.
 *
 * <p>Dùng bảng độ rộng gần đúng thay cho {@code java.awt.FontMetrics}: image JRE chạy trên server
 * không có font Arial nên AWT đo sai, hoặc lỗi vì thiếu thư viện font.
 */
final class TextFit {

    /** Khoảng cách dòng của Arial so với cỡ chữ. */
    private static final double LINE_HEIGHT = 1.2;

    /** Excel chừa một khe trắng ở mỗi mép trái, phải và ở trên, dưới ô (điểm). */
    private static final double PADDING = 2;

    /** Dự phòng 5% vì độ rộng ký tự chỉ là gần đúng: thà dòng hơi cao còn hơn mất chữ. */
    private static final double SAFETY = 1.05;

    private static final double BOLD = 1.08;

    private TextFit() {}

    /** Chiều cao (điểm) đủ hiện hết {@code text} trong ô rộng {@code cellWidth} điểm. */
    static double height(String text, double cellWidth, double fontSize, boolean bold) {
        double scale = fontSize * SAFETY * (bold ? BOLD : 1);
        int lines = lines(text, (cellWidth - 2 * PADDING) / scale);
        return lines * fontSize * LINE_HEIGHT + 2 * PADDING;
    }

    /** Số dòng khi xuống dòng theo từ; từ dài hơn cả dòng thì bị ngắt giữa chừng như Excel. */
    static int lines(String text, double lineWidth) {
        int lines = 0;
        for (String paragraph : text.split("\\R", -1)) {
            lines++;
            double used = 0;
            for (String word : paragraph.split(" ")) {
                double width = width(word);
                double space = used == 0 ? 0 : widthOf(' ');
                if (used > 0 && used + space + width > lineWidth) {
                    lines++;
                    used = 0;
                    space = 0;
                }
                used += space + width;
                while (used > lineWidth) {
                    lines++;
                    used -= lineWidth;
                }
            }
        }
        return lines;
    }

    /** Độ rộng tính theo cỡ chữ (em). Tách dấu ra trước: "ế" rộng bằng "e". */
    private static double width(String word) {
        return Normalizer.normalize(word, Normalizer.Form.NFD)
                .codePoints()
                .filter(c -> Character.getType(c) != Character.NON_SPACING_MARK)
                .mapToDouble(TextFit::widthOf)
                .sum();
    }

    /** Bề rộng gần đúng của ký tự Arial, làm tròn lên theo nhóm. */
    private static double widthOf(int c) {
        if (c > 0x2E80) {
            return 1; // chữ Hán, Nhật, Hàn, emoji
        }
        if ("mwMW@%".indexOf(c) >= 0) {
            return 0.95;
        }
        if (" ijltfrI.,:;'|/()[]!-".indexOf(c) >= 0) {
            return 0.33;
        }
        return Character.isUpperCase(c) ? 0.74 : 0.56;
    }
}
