package com.hhl.wms.service.mail;

import com.hhl.wms.config.ReturnMailProperties;
import java.io.IOException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Gửi qua SMTP cấu hình ở {@code spring.mail.*}. Mail text/plain, UTF-8. */
@Component
public class SmtpMailGateway implements MailGateway {

    private final JavaMailSender sender;
    private final ReturnMailProperties props;

    public SmtpMailGateway(JavaMailSender sender, ReturnMailProperties props) {
        this.sender = sender;
        this.props = props;
    }

    @Override
    public void send(Mail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(mail.to());
        message.setSubject(mail.subject());
        message.setText(mail.body());
        try {
            sender.send(message);
        } catch (MailException e) {
            Throwable cause = rootCause(e);
            throw new MailNotSentException(reason(cause), isSmtpDown(e, cause), e);
        }
    }

    /**
     * Spring gộp mọi lỗi gửi vào {@link MailSendException} nên phải nhìn vào nguyên nhân:
     *
     * <ul>
     *   <li>Lỗi khi mở kết nối: có {@code cause}. Máy chủ từ chối riêng 1 mail: không có {@code
     *       cause}, lỗi nằm trong {@code messageExceptions};
     *   <li>Mất kết nối hoặc hết giờ chờ giữa lúc gửi: nguyên nhân gốc là {@link IOException}. Tính
     *       là SMTP hỏng, nếu không 200 mail × 10 giây chờ sẽ kéo lượt chạy quá nửa giờ.
     * </ul>
     */
    private static boolean isSmtpDown(MailException e, Throwable rootCause) {
        return e instanceof MailAuthenticationException
                || (e instanceof MailSendException && e.getCause() != null)
                || rootCause instanceof IOException;
    }

    private static Throwable rootCause(MailException e) {
        if (e instanceof MailSendException send && send.getMessageExceptions().length > 0) {
            return NestedExceptionUtils.getMostSpecificCause(send.getMessageExceptions()[0]);
        }
        return NestedExceptionUtils.getMostSpecificCause(e);
    }

    /**
     * Lý do gọn trên 1 dòng cho log. Kèm tên lỗi vì có lỗi chỉ ghi mỗi tên máy chủ, ví dụ {@code
     * UnknownHostException: mailpit}; câu trả lời của SMTP có thể nhiều dòng nên gộp lại.
     */
    private static String reason(Throwable cause) {
        String message = String.valueOf(cause.getMessage()).strip().replaceAll("\\s+", " ");
        return cause.getClass().getSimpleName() + ": " + message;
    }
}
