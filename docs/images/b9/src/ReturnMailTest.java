import java.nio.file.*;
import java.util.*;

public class ReturnMailTest {
    static int pass = 0, total = 0;
    static void check(String name, boolean ok) { total++; if (ok) pass++; System.out.println((ok ? "PASS " : "FAIL ") + name); }
    static ReturnMail.ReturnedOrder o(String code, String sEmail, String rEmail) {
        return new ReturnMail.ReturnedOrder(code, 3, "NCC Ví Dụ A", "Số 1 đường Ví Dụ, tỉnh Không Có Thật", sEmail, "BNH Ví Dụ A", "Số 2 đường Ví Dụ, tỉnh Không Có Thật", rEmail);
    }
    public static void main(String[] a) throws Exception {
        ReturnMail rm = new ReturnMail(Path.of("templates/mail"));
        var ord = o("DH-261204-00001", "ncc-a@example.com", "bnh-a@example.com");
        // M-01 mẫu BNH đúng nguyên văn SRS
        var r = rm.render(ord, ReturnMail.Kind.RECEIVER);
        String expR = "Xin chào BNH Ví Dụ A, bạn có đơn hàng từ\nMã đơn: DH-261204-00001\nNgười gửi: NCC Ví Dụ A\nĐịa chỉ gửi: Số 1 đường Ví Dụ, tỉnh Không Có Thật\nDo đã quá 3 lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.\nTrân trọng cảm ơn.";
        check("M-01 mẫu BNH khớp SRS, gửi tới email BNH", r.body().equals(expR) && r.to().equals("bnh-a@example.com") && r.subject().equals("[WMS] Thông báo hoàn trả đơn hàng DH-261204-00001"));
        // M-02 mẫu NCC
        var s = rm.render(ord, ReturnMail.Kind.SUPPLIER);
        String expS = "Xin chào NCC Ví Dụ A, bạn có đơn hàng từ\nMã đơn: DH-261204-00001\nNgười nhận: BNH Ví Dụ A\nĐịa chỉ nhận: Số 2 đường Ví Dụ, tỉnh Không Có Thật\nDo đã quá 3 lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.\nTrân trọng cảm ơn.";
        check("M-02 mẫu NCC khớp SRS, gửi tới email NCC", s.body().equals(expS) && s.to().equals("ncc-a@example.com"));
        // M-03 ký tự đặc biệt ($, \) trong dữ liệu không làm hỏng render
        var sp = rm.render(new ReturnMail.ReturnedOrder("DH-1", 4, "A$1\\B", "x", "a@b.c", "C", "y", "d@e.f"), ReturnMail.Kind.SUPPLIER);
        check("M-03 dữ liệu chứa $ và \\ render đúng", sp.body().startsWith("Xin chào A$1\\B,") && sp.body().contains("quá 4 lần"));
        // M-04 thứ tự: theo đơn, BNH trước NCC
        List<String> seq = new ArrayList<>(); List<String> log = new ArrayList<>();
        var orders = List.of(ord, o("DH-261204-00002", "ncc-2@example.com", "bnh-2@example.com"));
        var sum = rm.sendAll(orders, m -> seq.add(m.orderCode() + ":" + m.kind()), log);
        check("M-04 thứ tự gửi đơn1 BNH, đơn1 NCC, đơn2 BNH, đơn2 NCC", seq.equals(List.of("DH-261204-00001:RECEIVER","DH-261204-00001:SUPPLIER","DH-261204-00002:RECEIVER","DH-261204-00002:SUPPLIER")) && sum.sent() == 4);
        // M-05 thiếu email → bỏ qua người đó, vẫn gửi người còn lại
        seq.clear(); log.clear();
        sum = rm.sendAll(List.of(o("DH-3", "ncc-3@example.com", null)), m -> seq.add(m.kind().name()), log);
        check("M-05 BNH không có email → skipped 1, NCC vẫn gửi", seq.equals(List.of("SUPPLIER")) && sum.skipped() == 1 && sum.sent() == 1);
        // M-06 1 mail lỗi không chặn mail sau
        seq.clear(); log.clear();
        sum = rm.sendAll(orders, m -> { if (m.orderCode().endsWith("1") && m.kind() == ReturnMail.Kind.RECEIVER) throw new RuntimeException("550 mailbox"); seq.add(m.orderCode()+":"+m.kind()); }, log);
        check("M-06 mail BNH đơn1 lỗi → failed 1, 3 mail còn lại vẫn gửi", sum.failed() == 1 && sum.sent() == 3 && log.get(0).startsWith("WARN SEND_FAIL DH-261204-00001 RECEIVER"));
        // M-07 SMTP sập: 3 lần liên tiếp không kết nối → dừng thử, còn lại tính lỗi
        int[] calls = {0}; log.clear();
        var many = new ArrayList<ReturnMail.ReturnedOrder>(); for (int i = 0; i < 50; i++) many.add(o("DH-" + i, "ncc@example.com", "bnh@example.com"));
        sum = rm.sendAll(many, m -> { calls[0]++; throw new ReturnMail.SmtpUnavailable("connect timed out"); }, log);
        check("M-07 SMTP down → chỉ thử 3 lần, 100 mail failed", calls[0] == 3 && sum.failed() == 100 && sum.sent() == 0);
        System.out.println(pass + "/" + total + " PASS");
    }
}
