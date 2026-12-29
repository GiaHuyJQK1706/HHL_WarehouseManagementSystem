package com.hhl.wms.file;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Độ rộng dùng trong test tính bằng em: chữ thường 0,56; chữ hoa 0,74; dấu cách 0,33. */
class TextFitTest {

    @Test
    void shortTextIsOneLine() {
        assertThat(TextFit.lines("Hà Nội", 10)).isEqualTo(1);
        assertThat(TextFit.lines("", 10)).isEqualTo(1);
    }

    /** Mỗi từ rộng 1,68 em nên dòng 4 em chỉ chứa 2 từ. */
    @Test
    void wrapsAtWords() {
        assertThat(TextFit.lines("aaa aaa", 4)).isEqualTo(1);
        assertThat(TextFit.lines("aaa aaa aaa", 4)).isEqualTo(2);
        assertThat(TextFit.lines("aaa aaa aaa aaa aaa", 4)).isEqualTo(3);
    }

    /** 20 chữ liền nhau rộng 11,2 em. */
    @Test
    void breaksWordLongerThanTheLine() {
        assertThat(TextFit.lines("a".repeat(20), 4)).isEqualTo(3);
        assertThat(TextFit.lines("b " + "a".repeat(20), 4)).isEqualTo(4);
    }

    @Test
    void lineBreaksInTheDataCount() {
        assertThat(TextFit.lines("dòng 1\ndòng 2\r\ndòng 3", 100)).isEqualTo(3);
    }

    /** Dấu tiếng Việt không làm chữ rộng thêm, dù lưu dạng dựng sẵn hay tổ hợp. */
    @Test
    void accentsDoNotAddWidth() {
        assertThat(TextFit.lines("eeeeeee", 4)).isEqualTo(1);
        assertThat(TextFit.lines("ếếếếếếế", 4)).isEqualTo(1);
        assertThat(TextFit.lines("e\u0302\u0301".repeat(7), 4)).isEqualTo(1);
    }

    @Test
    void biggerOrBolderTextIsNeverShorter() {
        String text = "Nhà cung cấp Ví Dụ có tên dài để thử xuống dòng";
        double base = TextFit.height(text, 170, 9, false);
        assertThat(TextFit.height(text, 170, 9, true)).isGreaterThanOrEqualTo(base);
        assertThat(TextFit.height(text, 170, 11, false)).isGreaterThan(base);
        assertThat(TextFit.height(text, 100, 9, false)).isGreaterThan(base);
    }
}
