package com.hhl.wms.service.mail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Soạn 2 mail hoàn hàng từ mẫu trong {@code templates/mail/} (thiết kế 2.9.4). File mẫu: dòng 1 là
 * tiêu đề, dòng 2 trống, còn lại là nội dung nguyên văn SRS.
 *
 * <p>Mẫu được đọc và soạn thử ngay lúc BE khởi động, nên mẫu sai (thiếu file, gõ nhầm tên tham số)
 * làm BE không chạy được, thay vì chỉ lộ ra khi đơn đã chuyển sang Hoàn hàng.
 */
@Component
public class MailTemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");
    private static final String SUBJECT_PREFIX = "Subject: ";

    private record Template(String subject, String body) {}

    private final Map<MailKind, Template> templates = new EnumMap<>(MailKind.class);

    public MailTemplateRenderer() {
        ReturnedOrder.Party party = new ReturnedOrder.Party("", "", "");
        ReturnedOrder sample = new ReturnedOrder(0, "", 0, "", 0, party, party);
        for (MailKind kind : MailKind.values()) {
            templates.put(kind, parse(kind.template(), read(kind.template())));
            render(sample, kind);
        }
    }

    public Mail render(ReturnedOrder order, MailKind kind) {
        Map<String, String> values =
                Map.of(
                        "orderCode", order.orderCode(),
                        "failCount", String.valueOf(order.failCount()),
                        "supplierName", order.supplier().name(),
                        "supplierAddress", order.supplier().address(),
                        "receiverName", order.receiver().name(),
                        "receiverAddress", order.receiver().address());
        Template template = templates.get(kind);
        return new Mail(
                kind.recipient(order),
                fill(template.subject(), values),
                fill(template.body(), values));
    }

    /**
     * Thay mọi {@code {{tên}}} trong 1 lượt quét, nên dữ liệu khách nhập có chứa {@code {{...}}}
     * vẫn được in nguyên văn chứ không bị thay tiếp.
     */
    static String fill(String text, Map<String, String> values) {
        return PLACEHOLDER
                .matcher(text)
                .replaceAll(match -> {
                    String value = values.get(match.group(1));
                    if (value == null) {
                        throw new IllegalStateException(
                                "No value for mail placeholder " + match.group());
                    }
                    // Dữ liệu có $ hoặc \ không bị hiểu là cú pháp thay thế của regex.
                    return Matcher.quoteReplacement(value);
                });
    }

    private static Template parse(String name, String text) {
        String[] parts = text.split("\\R", 3);
        if (parts.length < 3 || !parts[0].startsWith(SUBJECT_PREFIX) || !parts[1].isBlank()) {
            throw new IllegalStateException(
                    "Mail template %s must start with 'Subject: ...' and a blank line"
                            .formatted(name));
        }
        return new Template(parts[0].substring(SUBJECT_PREFIX.length()).strip(), parts[2].strip());
    }

    private static String read(String name) {
        try {
            return new ClassPathResource("templates/mail/" + name)
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read mail template " + name, e);
        }
    }
}
