package com.hhl.wms.service.mail;

/** 2 mail của mỗi đơn hoàn. Thứ tự khai báo là thứ tự gửi: BNH trước, NCC sau (thiết kế 2.9.5). */
public enum MailKind {
    RECEIVER("return-receiver.txt"),
    SUPPLIER("return-supplier.txt");

    private final String template;

    MailKind(String template) {
        this.template = template;
    }

    /** Tên file mẫu trong {@code templates/mail/}. */
    String template() {
        return template;
    }

    /** Email người nhận mail này; {@code null} nếu đơn không có. */
    String recipient(ReturnedOrder order) {
        return (this == RECEIVER ? order.receiver() : order.supplier()).email();
    }
}
