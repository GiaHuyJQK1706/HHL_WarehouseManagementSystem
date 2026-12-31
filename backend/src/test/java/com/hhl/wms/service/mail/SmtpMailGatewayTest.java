package com.hhl.wms.service.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.hhl.wms.config.ReturnMailProperties;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetup;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Gửi qua SMTP thật: nội dung tiếng Việt đến nơi còn nguyên, và phân biệt đúng "SMTP hỏng" với
 * "mail này bị từ chối" (thiết kế 2.9.5). Không cần DB.
 */
@Timeout(20)
class SmtpMailGatewayTest {

    @RegisterExtension
    static final GreenMailExtension SMTP =
            new GreenMailExtension(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));

    private static final Mail MAIL =
            new Mail(
                    "bnh@example.vn", "[WMS] Thông báo hoàn trả", "Xin chào Lê Văn Cường\nĐịa chỉ");

    @Test
    void sendsVietnamesePlainText() throws Exception {
        gateway(SMTP.getSmtp().getPort(), s -> {}).send(MAIL);

        MimeMessage received = SMTP.getReceivedMessages()[0];
        assertThat(received.getSubject()).isEqualTo("[WMS] Thông báo hoàn trả");
        assertThat(received.getFrom()[0]).hasToString("WMS <no-reply@wms.local>");
        assertThat(received.getAllRecipients())
                .extracting(Object::toString)
                .containsExactly("bnh@example.vn");
        assertThat(received.isMimeType("text/plain")).isTrue();
        assertThat(((String) received.getContent()).replace("\r\n", "\n").strip())
                .isEqualTo(MAIL.body());
    }

    @Test
    void connectionRefusedMeansSmtpDown() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        assertFails(gateway(closedPort, s -> {}), true, "ConnectException: ");
    }

    /** Máy chủ nhận kết nối rồi im lặng: hết giờ chờ phải tính là SMTP hỏng. */
    @Test
    void silentServerMeansSmtpDown() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            assertFails(gateway(silent.getLocalPort(), s -> {}), true, "");
        }
    }

    /** Chào hỏi bình thường rồi treo ở lệnh gửi: khác ca trên vì kết nối đã mở xong. */
    @Test
    void serverHangingMidMailMeansSmtpDown() throws Exception {
        try (FakeSmtp smtp = new FakeSmtp(null)) {
            assertFails(gateway(smtp.port(), s -> {}), true, "timed out");
        }
    }

    @Test
    void wrongPasswordMeansSmtpDown() {
        SMTP.setUser("wms", "right");
        assertFails(
                gateway(
                        SMTP.getSmtp().getPort(),
                        s -> {
                            s.setUsername("wms");
                            s.setPassword("wrong");
                            s.getJavaMailProperties().put("mail.smtp.auth", "true");
                        }),
                true,
                "535");
    }

    @Test
    void rejectedRecipientIsOnlyThisMail() throws Exception {
        try (FakeSmtp smtp = new FakeSmtp("550 5.1.1 no such user")) {
            assertFails(gateway(smtp.port(), s -> {}), false, "550 5.1.1 no such user");
        }
    }

    @Test
    void malformedAddressIsOnlyThisMail() {
        MailGateway gateway = gateway(SMTP.getSmtp().getPort(), s -> {});

        assertThatExceptionOfType(MailNotSentException.class)
                .isThrownBy(() -> gateway.send(new Mail("a b@@c", "s", "b")))
                .satisfies(e -> assertThat(e.isSmtpDown()).isFalse());
    }

    private static void assertFails(MailGateway gateway, boolean smtpDown, String reason) {
        assertThatExceptionOfType(MailNotSentException.class)
                .isThrownBy(() -> gateway.send(MAIL))
                .satisfies(e -> assertThat(e.isSmtpDown()).as(e.getMessage()).isEqualTo(smtpDown))
                .withMessageContaining(reason)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("\n"));
    }

    private static MailGateway gateway(int port, Consumer<JavaMailSenderImpl> customizer) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1");
        sender.setPort(port);
        sender.setDefaultEncoding("UTF-8");
        sender.getJavaMailProperties().put("mail.smtp.connectiontimeout", "500");
        sender.getJavaMailProperties().put("mail.smtp.timeout", "500");
        customizer.accept(sender);
        return new SmtpMailGateway(sender, new ReturnMailProperties("WMS <no-reply@wms.local>", 3));
    }

    /**
     * SMTP tối giản cho 1 kết nối: nhận mọi lệnh, riêng {@code RCPT} thì trả {@code rcptReply},
     * hoặc im lặng nếu null. GreenMail không giả lập được 2 tình huống này.
     */
    private static class FakeSmtp implements AutoCloseable {

        private final ServerSocket server;

        FakeSmtp(String rcptReply) throws IOException {
            server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
            Thread.ofVirtual().start(() -> serve(rcptReply));
        }

        int port() {
            return server.getLocalPort();
        }

        private void serve(String rcptReply) {
            try (Socket socket = server.accept()) {
                OutputStream out = socket.getOutputStream();
                reply(out, "220 fake");
                BufferedReader lines =
                        new BufferedReader(
                                new InputStreamReader(
                                        socket.getInputStream(), StandardCharsets.US_ASCII));
                for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                    if (!line.startsWith("RCPT")) {
                        reply(out, "250 ok");
                    } else if (rcptReply != null) {
                        reply(out, rcptReply);
                    }
                }
            } catch (IOException e) {
                // client đã đóng kết nối: hết việc
            }
        }

        private static void reply(OutputStream out, String line) throws IOException {
            out.write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }
}
