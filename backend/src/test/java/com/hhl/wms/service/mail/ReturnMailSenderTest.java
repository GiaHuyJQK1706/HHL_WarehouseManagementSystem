package com.hhl.wms.service.mail;

import static com.hhl.wms.service.mail.ReturnedOrders.order;
import static org.assertj.core.api.Assertions.assertThat;

import com.hhl.wms.config.ReturnMailProperties;
import com.hhl.wms.service.mail.ReturnMailSender.Summary;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** RT-04 → RT-07: thứ tự gửi và cách đếm khi thiếu email, mail lỗi, SMTP sập. */
class ReturnMailSenderTest {

    /** Ghi lại địa chỉ của mọi lần thử gửi; {@code failure} khác null thì ném lỗi đó. */
    private final List<String> attempts = new ArrayList<>();

    private RuntimeException[] failures = {};

    private final ReturnMailSender sender =
            new ReturnMailSender(
                    new MailTemplateRenderer(),
                    mail -> {
                        attempts.add(mail.to());
                        int i = attempts.size() - 1;
                        if (i < failures.length && failures[i] != null) {
                            throw failures[i];
                        }
                    },
                    new ReturnMailProperties("WMS <no-reply@wms.local>", 3));

    private static final RuntimeException DOWN =
            new MailNotSentException("connect timed out", true, null);
    private static final RuntimeException REJECTED =
            new MailNotSentException("550 no such user", false, null);

    /** NFR-07: theo thứ tự đơn, trong mỗi đơn BNH trước NCC. */
    @Test
    void rt04_sendsReceiverThenSupplierOrderByOrder() {
        assertThat(sender.sendAll(orders(2))).isEqualTo(new Summary(4, 0, 0));
        assertThat(attempts).containsExactly("r1", "s1", "r2", "s2");
    }

    @Test
    void rt05_missingEmailIsSkippedAndTheOtherStillSent() {
        Summary summary = sender.sendAll(List.of(order(1, null, "s1"), order(2, "r2", " ")));

        assertThat(summary).isEqualTo(new Summary(2, 2, 0));
        assertThat(attempts).containsExactly("s1", "r2");
    }

    @Test
    void rt06_rejectedMailDoesNotStopTheRest() {
        failures = new RuntimeException[] {REJECTED};

        assertThat(sender.sendAll(orders(2))).isEqualTo(new Summary(3, 0, 1));
        assertThat(attempts).containsExactly("r1", "s1", "r2", "s2");
    }

    @Test
    void rt07_stopsTryingAfterThreeSmtpFailuresInARow() {
        failures = new RuntimeException[] {DOWN, DOWN, DOWN};

        assertThat(sender.sendAll(orders(50))).isEqualTo(new Summary(0, 0, 100));
        assertThat(attempts).hasSize(3);
    }

    /** Thiếu email vẫn là "bỏ qua" dù SMTP đang sập, để batch_log phản ánh đúng dữ liệu. */
    @Test
    void missingEmailIsStillSkippedWhileSmtpIsDown() {
        failures = new RuntimeException[] {DOWN, DOWN, DOWN};

        assertThat(sender.sendAll(List.of(order(1, "r1", "s1"), order(2, "r2", null))))
                .isEqualTo(new Summary(0, 1, 3));
    }

    /** Chỉ tính các lần hỏng liên tiếp: gửi được, hoặc máy chủ có trả lời, thì đếm lại từ đầu. */
    @Test
    void smtpFailureCountRestartsWheneverTheServerAnswers() {
        failures = new RuntimeException[] {DOWN, DOWN, null, DOWN, DOWN, REJECTED, DOWN, DOWN};

        assertThat(sender.sendAll(orders(5))).isEqualTo(new Summary(3, 0, 7));
        assertThat(attempts).hasSize(10);
    }

    /** Lỗi ngoài dự kiến cũng không được làm dừng lượt: đơn đã commit, batch_log cần kết quả. */
    @Test
    void unexpectedErrorOnlyCountsAsOneFailedMail() {
        failures = new RuntimeException[] {new NullPointerException("bug")};

        assertThat(sender.sendAll(orders(1))).isEqualTo(new Summary(1, 0, 1));
    }

    private static List<ReturnedOrder> orders(int n) {
        return IntStream.rangeClosed(1, n).mapToObj(i -> order(i, "r" + i, "s" + i)).toList();
    }
}
