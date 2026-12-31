package com.hhl.wms.service.mail;

/** Cổng gửi mail. Tách interface để kiểm thử thứ tự gửi và xử lý lỗi mà không cần SMTP. */
public interface MailGateway {

    /**
     * Gửi 1 mail, chờ đến khi máy chủ SMTP nhận hoặc từ chối.
     *
     * @throws MailNotSentException không gửi được
     */
    void send(Mail mail);
}
