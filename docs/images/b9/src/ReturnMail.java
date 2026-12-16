import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Mẫu mail hoàn hàng (SRS) + gửi theo thứ tự đơn, BNH trước NCC sau (NFR-07, Q-08). */
public final class ReturnMail {
    public enum Kind { RECEIVER, SUPPLIER }
    public record ReturnedOrder(String orderCode, int failCount, String supplierName, String supplierAddress,
                                String supplierEmail, String receiverName, String receiverAddress, String receiverEmail) {}
    public record Mail(String to, String subject, String body, String orderCode, Kind kind) {}
    public record Summary(int sent, int skipped, int failed) {}
    /** Cổng gửi mail (bản thật bọc JavaMailSender). Ném ConnectException-like khi không kết nối được SMTP. */
    public interface MailGateway { void send(Mail m) throws Exception; }
    public static final class SmtpUnavailable extends Exception { public SmtpUnavailable(String m){super(m);} }

    private static final Pattern PH = Pattern.compile("\\{\\{(\\w+)}}");
    private final Map<Kind,String> templates = new EnumMap<>(Kind.class);

    public ReturnMail(Path dir) throws Exception {
        templates.put(Kind.RECEIVER, Files.readString(dir.resolve("return-receiver.txt"), StandardCharsets.UTF_8));
        templates.put(Kind.SUPPLIER, Files.readString(dir.resolve("return-supplier.txt"), StandardCharsets.UTF_8));
    }

    public Mail render(ReturnedOrder o, Kind k) {
        Map<String,String> v = Map.of("orderCode", o.orderCode(), "failCount", String.valueOf(o.failCount()),
            "supplierName", o.supplierName(), "supplierAddress", o.supplierAddress(),
            "receiverName", o.receiverName(), "receiverAddress", o.receiverAddress());
        Matcher m = PH.matcher(templates.get(k)); StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String val = v.get(m.group(1));
            if (val == null) throw new IllegalStateException("Thiếu giá trị cho {{" + m.group(1) + "}}");
            m.appendReplacement(sb, Matcher.quoteReplacement(val));
        }
        m.appendTail(sb);
        String[] parts = sb.toString().split("\n", 3);           // dòng 1 = Subject, dòng 2 trống, còn lại = body
        String subject = parts[0].substring("Subject: ".length());
        return new Mail(k == Kind.RECEIVER ? o.receiverEmail() : o.supplierEmail(), subject, parts[2].strip(), o.orderCode(), k);
    }

    /** Gửi tuần tự; lỗi 1 mail chỉ log; SMTP không kết nối được 3 lần liên tiếp → dừng, phần còn lại tính lỗi. */
    public Summary sendAll(List<ReturnedOrder> orders, MailGateway gw, List<String> log) {
        int sent = 0, skipped = 0, failed = 0, consecutiveDown = 0; boolean down = false;
        for (ReturnedOrder o : orders) {
            for (Kind k : List.of(Kind.RECEIVER, Kind.SUPPLIER)) {
                Mail mail = render(o, k);
                if (mail.to() == null || mail.to().isBlank()) { skipped++; log.add("WARN NO_EMAIL " + o.orderCode() + " " + k); continue; }
                if (down) { failed++; log.add("WARN SMTP_DOWN " + o.orderCode() + " " + k); continue; }
                try { gw.send(mail); sent++; consecutiveDown = 0; }
                catch (SmtpUnavailable e) { failed++; log.add("WARN SEND_FAIL " + o.orderCode() + " " + k);
                    if (++consecutiveDown >= 3) down = true; }
                catch (Exception e) { failed++; consecutiveDown = 0; log.add("WARN SEND_FAIL " + o.orderCode() + " " + k); }
            }
        }
        return new Summary(sent, skipped, failed);
    }
}
