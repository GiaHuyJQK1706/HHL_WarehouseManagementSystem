import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Sinh file mẫu từ template + kiểm tra (tương đương UT bước 6). */
public class Demo {
    static int pass = 0, total = 0;
    static void check(String n, boolean ok) { total++; if (ok) pass++; System.out.println((ok ? "PASS " : "FAIL ") + n); }
    public static void main(String[] a) throws Exception {
        Path T = Path.of(a[0]), O = Path.of(a[1]); Files.createDirectories(O);
        LocalDateTime now = LocalDateTime.of(2026, 12, 7, 14, 30, 5);

        // ---- Import: file hợp lệ + file có lỗi, dựng từ template
        Object[][] good = {
            {"1", "Shop XYZ", "20 Hoàng Quốc Việt, Cầu Giấy, Hà Nội", "0933444555", "xyz@shop.vn", "21.0465", "105.8008", "Lê Văn Cường", "10 Nghĩa Tân, Cầu Giấy, Hà Nội", "0966111222", "cuong.le@gmail.com", "21.045", "105.792"},
            {"2", "Nhà sách Minh An", "88 Láng Hạ, Đống Đa, Hà Nội", "0243567890", "", "21.0133", "105.8133", "Đỗ Gia Huy", "107 Nguyễn Văn Trỗi, phường Phương Liệt, Hà Nội", "0912345678", "", "21.028761501460578", 105.7766},
            // Dữ liệu giả: tên, địa chỉ, SĐT, email không có thật
            {"3", "NCC Ví Dụ A", "Số 1 đường Ví Dụ, tỉnh Không Có Thật", "0000000101", "ncc-a@example.com", "21.0133", "105.8133", "BNH Ví Dụ A", "Số 2 đường Ví Dụ, tỉnh Không Có Thật", "0000000201", "bnh-a@example.com", "21.0362", "105.7906"},
            {"4", "NCC Ví Dụ B", "Số 3 đường Ví Dụ, tỉnh Không Có Thật", "0000000102", "", "21.0465", "105.8008", "BNH Ví Dụ B", "Số 4 đường Ví Dụ, tỉnh Không Có Thật", "0000000202", "", "21.007", "105.7816"}};
        Object[][] bad = {
            good[0],
            {"2", "Công ty TNHH Thương mại Dịch vụ Xuất nhập khẩu Hà Nội Mới", "88 Láng Hạ", "0243567890", "lienhe-at-shop.vn", "21.0133", "105.8133", "Đỗ Gia Huy", "x".repeat(201), "09123abc", "ha@mail.vn", "95", "105.7766"},
            {"3", "", "", "", "", "", "", "", "", "", "", "", ""},                       // dòng trống → bỏ qua
            {"4", "Shop B", "12 Kim Mã", "", "b@shop.vn", "abc", "-181", "Nguyễn Văn B", "5 Đội Cấn", "0900000001", "", "21.03", "105.81"}};
        writeImport(T, O.resolve("INB_ImportData_sample_ok.xlsx"), good);
        writeImport(T, O.resolve("INB_ImportData_sample_error.xlsx"), bad);
        try (var wb = new XSSFWorkbook(Files.newInputStream(O.resolve("INB_ImportData_sample_ok.xlsx")))) {
            var r = WmsExcel.readImport(wb);
            check("IM-01 file hợp lệ: 4 dòng, 0 lỗi; ô Text 21.028761501460578 giữ đủ 15 số lẻ; ô số 105.7766 đọc đúng", r.rows().size() == 4 && r.errors().isEmpty() && r.rows().get(1).v()[11].equals("21.028761501460578") && r.rows().get(1).v()[12].equals("105.7766"));
        }
        try (var wb = new XSSFWorkbook(Files.newInputStream(O.resolve("INB_ImportData_sample_error.xlsx")))) {
            var r = WmsExcel.readImport(wb);
            String e2 = WmsExcel.errorText(r.errors().get(0).errors()), e4 = WmsExcel.errorText(r.errors().get(1).errors());
            System.out.println("   dòng 3: " + e2 + "\n   dòng 5: " + e4);
            check("IM-02 3 dòng dữ liệu (dòng trống bỏ qua), 2 dòng lỗi ở Excel row 3 và 5", r.rows().size() == 3 && r.errors().size() == 2 && r.errors().get(0).excelRow() == 3 && r.errors().get(1).excelRow() == 5);
            check("IM-03 gộp lỗi đúng quy tắc SRS (theo loại, cột trong ngoặc, '; ')",
                e2.equals("Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Chuỗi chỉ bao gồm số(SĐT BNH); Thông tin không đúng định dạng(Email NCC); Số vượt quá giá trị tối đa(Vĩ độ BNH)")
                && e4.equals("Thông tin bắt buộc nhập(SĐT NCC); Thông tin không đúng định dạng(Vĩ độ NCC); Số nhỏ hơn giá trị tối thiểu(Kinh độ NCC)"));
            WmsExcel.writeErrorFile(wb, r);
            try (var out = Files.newOutputStream(O.resolve("INB_ImportError_20261207.xlsx"))) { wb.write(out); }
        }
        try (var wb = new XSSFWorkbook(Files.newInputStream(O.resolve("INB_ImportError_20261207.xlsx")))) {
            Sheet s = wb.getSheetAt(0);
            check("IM-04 file lỗi: giữ đủ 4 dòng, cột N có tiêu đề + nội dung, dòng hợp lệ để trống N", wb.getNumberOfSheets() == 1 && s.getRow(4).getCell(13) != null && (s.getRow(5) == null || s.getRow(5).getCell(13) == null)
                && "Thông tin lỗi".equals(s.getRow(0).getCell(13).getStringCellValue()) && s.getRow(2).getCell(13).getStringCellValue().startsWith("Chuỗi vượt") && s.getRow(1).getCell(13) == null);
        }
        try (var wb = new XSSFWorkbook()) {                                     // sai mẫu
            wb.createSheet("x").createRow(0).createCell(0).setCellValue("Mã");
            try { WmsExcel.readImport(wb); check("IM-05 sai tiêu đề → SYSS-0012", false); }
            catch (WmsExcel.FileFormatException e) { check("IM-05 sai tiêu đề → SYSS-0012", e.code.equals("SYSS-0012")); }
        }

        // ---- Nhãn
        List<WmsExcel.LabelOrder> orders = List.of(
            new WmsExcel.LabelOrder("DH-261207-00001", LocalDateTime.of(2026, 12, 7, 8, 15), "Shop XYZ", "20 Hoàng Quốc Việt, Cầu Giấy, Hà Nội", "0933444555",
                "Lê Văn Cường", "10 Nghĩa Tân, Cầu Giấy, Hà Nội", "0966111222", "K-ND", "Kho Nghĩa Đô", "Số 29, đường Nghĩa Đô, phường Nghĩa Đô, quận Cầu Giấy, thành phố Hà Nội"),
            new WmsExcel.LabelOrder("DH-261207-00002", LocalDateTime.of(2026, 12, 7, 9, 40), "Nhà sách Minh An", "88 Láng Hạ, Đống Đa, Hà Nội", "0243567890",
                "Đỗ Gia Huy", "107 Nguyễn Văn Trỗi, phường Phương Liệt, Hà Nội", "0912345678",
                "K-HVT", "Kho Hoàng Văn Thái", "Số 146 Hoàng Văn Thái, phường Khương Mai, quận Thanh Xuân, thành phố Hà Nội"),
            // Dữ liệu giả
            new WmsExcel.LabelOrder("DH-261207-00003", LocalDateTime.of(2026, 12, 7, 10, 5), "NCC Ví Dụ A", "Số 1 đường Ví Dụ, tỉnh Không Có Thật", "0000000101",
                "BNH Ví Dụ A", "Số 2 đường Ví Dụ, tỉnh Không Có Thật", "0000000201", "K-ND", "Kho Nghĩa Đô", "Số 29, đường Nghĩa Đô, phường Nghĩa Đô, quận Cầu Giấy, thành phố Hà Nội"),
            new WmsExcel.LabelOrder("DH-261207-00004", LocalDateTime.of(2026, 12, 7, 10, 30), "NCC Ví Dụ B", "Số 3 đường Ví Dụ, tỉnh Không Có Thật", "0000000102",
                "BNH Ví Dụ B", "Số 4 đường Ví Dụ, tỉnh Không Có Thật", "0000000202",
                "K-HVT", "Kho Hoàng Văn Thái", "Số 146 Hoàng Văn Thái, phường Khương Mai, quận Thanh Xuân, thành phố Hà Nội"));
        try (var wb = WmsExcel.writeLabels(Files.newInputStream(T.resolve("LabelTemp.xlsx")), orders, "https://wms.example.vn", now);
             var out = Files.newOutputStream(O.resolve("Labels_20261207.xlsx"))) { wb.write(out); }
        try (var wb = new XSSFWorkbook(Files.newInputStream(O.resolve("Labels_20261207.xlsx")))) {
            XSSFSheet s = wb.getSheetAt(0);
            var ps = s.getPrintSetup();
            check("LB-01 4 sheet tên = mã đơn, không còn sheet Template", wb.getNumberOfSheets() == 4 && s.getSheetName().equals("DH-261207-00001") && wb.getSheetName(1).equals("DH-261207-00002"));
            check("LB-02 A5 + lề 1,9/1,4/0,8 cm", ps.getPaperSize() == PrintSetup.A5_PAPERSIZE && Math.abs(s.getMargin(PageMargin.TOP) - 1.9 / 2.54) < 1e-6
                && Math.abs(s.getMargin(PageMargin.LEFT) - 1.4 / 2.54) < 1e-6 && Math.abs(s.getMargin(PageMargin.HEADER) - 0.8 / 2.54) < 1e-6);
            check("LB-03 mỗi sheet 2 ảnh (Code128 + QR), không còn placeholder", s.getDrawingPatriarch().getShapes().size() == 2 && noPlaceholder(s) && noPlaceholder(wb.getSheetAt(1)));
        }

        // ---- Report01 / 02
        var h = new WmsExcel.Header(WmsExcel.PeriodType.DAY, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), "user01", now);
        List<LocalDate> days = new ArrayList<>(); for (var d = h.from(); !d.isAfter(h.to()); d = d.plusDays(1)) days.add(d);
        var whs = List.of(new WmsExcel.Wh("K-TTT", "Kho Tôn Thất Thuyết"), new WmsExcel.Wh("K-ND", "Kho Nghĩa Đô"), new WmsExcel.Wh("K-MD", "Kho Miếu Đầm"));
        Random rnd = new Random(7); Map<String, Map<LocalDate, Long>> c1 = new HashMap<>(); Map<String, Map<LocalDate, WmsExcel.Perf>> c2 = new HashMap<>();
        for (var w : whs) for (var d : days) {
            if (rnd.nextInt(5) > 0) c1.computeIfAbsent(w.code(), k -> new HashMap<>()).put(d, (long) rnd.nextInt(40));
            long[] ld = new long[5]; long f = 0; for (int k = 0; k < 5; k++) { ld[k] = rnd.nextInt(3); f += ld[k]; }
            c2.computeIfAbsent(w.code(), k -> new HashMap<>()).put(d, new WmsExcel.Perf(rnd.nextInt(30), f, ld));
        }
        try (var wb = WmsExcel.writeReport01(Files.newInputStream(T.resolve("Report01.xlsx")), h, whs, days, c1);
             var out = Files.newOutputStream(O.resolve("Report01_20261207143005.xlsx"))) { wb.write(out); }
        Map<String, String> reasons = new LinkedHashMap<>(); reasons.put("LD1", "Khách hàng vắng, hẹn giao sau"); reasons.put("LD2", "Không liên hệ được với khách hàng");
        reasons.put("LD3", "Từ chối nhận vì hàng không như mô tả"); reasons.put("LD4", "Từ chối nhận vì kiện hàng rách/móp"); reasons.put("LD5", "Lý do khác");
        try (var wb = WmsExcel.writeReport02(Files.newInputStream(T.resolve("Report02.xlsx")), h, whs, days, c2, reasons);
             var out = Files.newOutputStream(O.resolve("Report02_20261207143005.xlsx"))) { wb.write(out); }
        try (var wb = new XSSFWorkbook(Files.newInputStream(O.resolve("Report01_20261207143005.xlsx")))) {
            var ev = wb.getCreationHelper().createFormulaEvaluator(); Sheet s = wb.getSheet("BaoCao");
            long expect = c1.values().stream().flatMap(m -> m.values().stream()).mapToLong(Long::longValue).sum();
            double grand = ev.evaluate(s.getRow(9 + days.size()).getCell(2 + whs.size())).getNumberValue();
            check("RP-01 Report01: 1 sheet BaoCao, 7 ngày × 3 kho, kỳ thiếu dữ liệu = 0, tổng = " + expect, wb.getNumberOfSheets() == 1
                && s.getRow(9).getCell(1).getStringCellValue().equals("01/12/2026") && grand == expect && noPlaceholder(s));
        }
        try (var wb = new XSSFWorkbook(Files.newInputStream(O.resolve("Report02_20261207143005.xlsx")))) {
            var ev = wb.getCreationHelper().createFormulaEvaluator(); Sheet s = wb.getSheet("K-ND");
            long succ = c2.get("K-ND").values().stream().mapToLong(WmsExcel.Perf::success).sum();
            double got = ev.evaluate(s.getRow(9 + days.size()).getCell(2)).getNumberValue();
            check("RP-02 Report02: 3 sheet K-TTT, K-ND, K-MD; tổng giao thành công K-ND = " + succ + "; tiêu đề lý do LD1..LD5",
                wb.getNumberOfSheets() == 3 && wb.getSheetName(0).equals("K-TTT") && got == succ && s.getRow(8).getCell(6).getStringCellValue().startsWith("LD1: Khách") && noPlaceholder(s));
        }
        System.out.println(pass + "/" + total + " PASS");
    }
    static boolean noPlaceholder(Sheet s) { for (Row r : s) for (Cell c : r) if (c.getCellType() == CellType.STRING && c.getStringCellValue().contains("${")) return false; return true; }
    static void writeImport(Path T, Path out, Object[][] rows) throws Exception {
        try (var wb = new XSSFWorkbook(Files.newInputStream(T.resolve("INB_ImportData.xlsx")))) {
            Sheet s = wb.getSheetAt(0);
            for (int i = 0; i < rows.length; i++) { Row r = s.getRow(i + 1) == null ? s.createRow(i + 1) : s.getRow(i + 1);
                for (int c = 0; c < 13; c++) { Cell x = r.getCell(c) == null ? r.createCell(c) : r.getCell(c); Object v = rows[i][c];
                    if (v instanceof Double d) x.setCellValue(d); else if (!"".equals(v)) x.setCellValue((String) v); } }
            try (var o = Files.newOutputStream(out)) { wb.write(o); }
        }
    }
}
