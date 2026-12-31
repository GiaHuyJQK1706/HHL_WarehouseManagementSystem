package com.hhl.wms.service.mail;

import com.hhl.wms.config.ReturnMailProperties;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Gửi mail cho các đơn vừa hoàn (thiết kế 2.9.5): tuần tự trên 1 thread để giữ đúng thứ tự đơn, mỗi
 * đơn BNH trước rồi NCC (NFR-07).
 *
 * <p>Chỉ được gọi sau khi đơn đã commit. Lỗi mail không bao giờ ném ra ngoài: chỉ ghi log kèm mã
 * đơn và đếm, đơn vẫn là Hoàn hàng (Q-08). Mail lỗi không tự gửi lại để tránh trùng (A-05).
 */
@Component
public class ReturnMailSender {

    private static final Logger log = LoggerFactory.getLogger(ReturnMailSender.class);

    /** Số mail đã gửi, bỏ qua vì không có email, và gửi lỗi. */
    public record Summary(int sent, int skipped, int failed) {}

    private final MailTemplateRenderer renderer;
    private final MailGateway gateway;
    private final ReturnMailProperties props;

    public ReturnMailSender(
            MailTemplateRenderer renderer, MailGateway gateway, ReturnMailProperties props) {
        this.renderer = renderer;
        this.gateway = gateway;
        this.props = props;
    }

    /**
     * @param orders theo đúng thứ tự đã xử lý trong DB
     */
    public Summary sendAll(List<ReturnedOrder> orders) {
        int sent = 0;
        int skipped = 0;
        int failed = 0;
        int smtpDown = 0; // số lần liên tiếp không dùng được SMTP
        for (ReturnedOrder order : orders) {
            for (MailKind kind : MailKind.values()) {
                String to = kind.recipient(order);
                if (to == null || to.isBlank()) {
                    skipped++;
                    log.warn("[RETURN] NO_EMAIL {} {}", order.orderCode(), kind);
                    continue;
                }
                // SMTP sập thì ngừng thử, chỉ ghi mã đơn chưa gửi: mỗi lần thử có thể mất 5–10
                // giây.
                if (smtpDown >= props.smtpDownThreshold()) {
                    failed++;
                    log.warn("[RETURN] SMTP_DOWN {} {}", order.orderCode(), kind);
                    continue;
                }
                try {
                    gateway.send(renderer.render(order, kind));
                    sent++;
                    smtpDown = 0;
                } catch (RuntimeException e) {
                    failed++;
                    smtpDown =
                            e instanceof MailNotSentException m && m.isSmtpDown()
                                    ? smtpDown + 1
                                    : 0;
                    log.warn(
                            "[RETURN] SEND_FAIL {} {} {}", order.orderCode(), kind, e.getMessage());
                }
            }
        }
        return new Summary(sent, skipped, failed);
    }
}
