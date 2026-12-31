package com.hhl.wms.service.mail;

/** 1 mail gửi không thành công. */
public class MailNotSentException extends RuntimeException {

    private final boolean smtpDown;

    /**
     * @param smtpDown {@code true} nếu hỏng cả đường gửi (không kết nối, không đăng nhập được),
     *     mail sau gần như chắc chắn cũng lỗi; {@code false} nếu chỉ mail này bị từ chối
     */
    public MailNotSentException(String message, boolean smtpDown, Throwable cause) {
        super(message, cause);
        this.smtpDown = smtpDown;
    }

    public boolean isSmtpDown() {
        return smtpDown;
    }
}
