import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.*;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/** Prototype ID 2.10: đọc/ghi 4 loại file theo template (Apache POI 5 + ZXing 3.5). Dùng lại ở bước Coding. */
public final class WmsExcel {
    static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    static final DateTimeFormatter M = DateTimeFormatter.ofPattern("MM/yyyy");

    // ============================================================ 1. Import + file lỗi
    public static final String[] HEADERS = {"STT", "Tên NCC", "Địa chỉ NCC", "SĐT NCC", "Email NCC", "Vĩ độ NCC", "Kinh độ NCC",
            "Tên BNH", "Địa chỉ BNH", "SĐT BNH", "Email BNH", "Vĩ độ BNH", "Kinh độ BNH"};
    /** Thứ tự loại lỗi trong cột "Thông tin lỗi" (theo mã SYSS tăng dần của ý nghĩa: thiếu → dài → số → định dạng → min → max). */
    public enum Err {
        REQUIRED("SYSS-0011", "Thông tin bắt buộc nhập"), TOO_LONG("SYSS-0003", "Chuỗi vượt quá số ký tự"),
        DIGITS("SYSS-0004", "Chuỗi chỉ bao gồm số"), FORMAT("SYSS-0005", "Thông tin không đúng định dạng"),
        MIN("SYSS-0006", "Số nhỏ hơn giá trị tối thiểu"), MAX("SYSS-0007", "Số vượt quá giá trị tối đa");
        final String code, text; Err(String c, String t) { code = c; text = t; }
    }
    public static final class FileFormatException extends Exception { final String code; FileFormatException(String c, String m) { super(m); code = c; } }
    public record ImportRow(int excelRow, String[] v) {}
    public record RowError(int excelRow, Map<Err, List<Integer>> errors) {}   // cột 0-based
    public record ImportResult(List<ImportRow> rows, List<RowError> errors) {}

    static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    static final Pattern DIGITS = Pattern.compile("^[0-9]+$");
    static final Pattern DECIMAL = Pattern.compile("^[-+]?[0-9]+(\\.[0-9]{1,15})?$");

    public static ImportResult readImport(Workbook wb) throws FileFormatException {
        Sheet s = wb.getSheetAt(0); DataFormatter fmt = new DataFormatter();
        Row h = s.getRow(0);
        for (int c = 0; c < HEADERS.length; c++)
            if (h == null || !HEADERS[c].equals(text(h.getCell(c), fmt))) throw new FileFormatException("SYSS-0012", "Sai dòng tiêu đề ở cột " + (char) ('A' + c));
        List<ImportRow> rows = new ArrayList<>(); List<RowError> errs = new ArrayList<>();
        for (int r = 1; r <= s.getLastRowNum(); r++) {
            Row row = s.getRow(r); String[] v = new String[13]; boolean empty = true;
            for (int c = 1; c < 13; c++) { v[c] = row == null ? "" : text(row.getCell(c), fmt); if (!v[c].isEmpty()) empty = false; }
            if (empty) continue;                                         // dòng trống hoàn toàn: bỏ qua (cột STT không tính)
            rows.add(new ImportRow(r + 1, v));
            if (rows.size() > 1000) throw new FileFormatException("SYSS-0010", "Giá trị vượt quá quy định 1000 dòng");
            Map<Err, List<Integer>> e = validate(v);
            if (!e.isEmpty()) errs.add(new RowError(r + 1, e));
        }
        if (rows.isEmpty()) throw new FileFormatException("SYSS-0012", "File không có dòng dữ liệu");
        return new ImportResult(rows, errs);
    }
    /** Ô số (người dùng gõ số vào ô General) đổi về chuỗi đầy đủ, không làm tròn theo định dạng hiển thị. */
    static String text(Cell c, DataFormatter fmt) {
        if (c == null) return "";
        if (c.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(c))
            return BigDecimal.valueOf(c.getNumericCellValue()).stripTrailingZeros().toPlainString();
        return fmt.formatCellValue(c).trim();
    }
    static Map<Err, List<Integer>> validate(String[] v) {
        Map<Err, List<Integer>> e = new EnumMap<>(Err.class);
        for (int base : new int[]{1, 7}) {                               // B..G (NCC), H..M (BNH)
            str(e, v, base, 50, true); str(e, v, base + 1, 200, true);
            int p = base + 2;
            if (v[p].isEmpty()) add(e, Err.REQUIRED, p);
            else { if (!DIGITS.matcher(v[p]).matches()) add(e, Err.DIGITS, p); if (v[p].length() > 11) add(e, Err.TOO_LONG, p); }
            int m = base + 3;
            if (!v[m].isEmpty()) { if (v[m].length() > 50) add(e, Err.TOO_LONG, m); if (!EMAIL.matcher(v[m]).matches()) add(e, Err.FORMAT, m); }
            num(e, v, base + 4, 90); num(e, v, base + 5, 180);
        }
        return e;
    }
    static void str(Map<Err, List<Integer>> e, String[] v, int c, int max, boolean req) {
        if (v[c].isEmpty()) { if (req) add(e, Err.REQUIRED, c); } else if (v[c].codePointCount(0, v[c].length()) > max) add(e, Err.TOO_LONG, c);
    }
    static void num(Map<Err, List<Integer>> e, String[] v, int c, int lim) {
        if (v[c].isEmpty()) { add(e, Err.REQUIRED, c); return; }
        if (!DECIMAL.matcher(v[c]).matches()) { add(e, Err.FORMAT, c); return; }
        BigDecimal d = new BigDecimal(v[c]);
        if (d.compareTo(BigDecimal.valueOf(-lim)) < 0) add(e, Err.MIN, c);
        if (d.compareTo(BigDecimal.valueOf(lim)) > 0) add(e, Err.MAX, c);
    }
    static void add(Map<Err, List<Integer>> e, Err k, int col) { e.computeIfAbsent(k, x -> new ArrayList<>()).add(col); }

    /** "Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Thông tin không đúng định dạng(Email BNH)" */
    public static String errorText(Map<Err, List<Integer>> e) {
        StringJoiner sj = new StringJoiner("; ");
        e.forEach((k, cols) -> { StringJoiner c = new StringJoiner(", "); cols.stream().sorted().forEach(i -> c.add(HEADERS[i])); sj.add(k.text + "(" + c + ")"); });
        return sj.toString();
    }
    /** Ghi thẳng vào workbook đã upload: thêm cột N "Thông tin lỗi", tô nền ô lỗi. Giữ nguyên mọi dòng (Q-10). */
    public static void writeErrorFile(Workbook wb, ImportResult res) {
        Sheet s = wb.getSheetAt(0);
        CellStyle head = wb.createCellStyle(); head.cloneStyleFrom(s.getRow(0).getCell(12).getCellStyle());
        Font red = wb.createFont(); red.setColor(IndexedColors.RED.getIndex()); red.setFontName("Arial"); red.setFontHeightInPoints((short) 10);
        CellStyle msg = wb.createCellStyle(); msg.setFont(red); msg.setWrapText(true); msg.setVerticalAlignment(VerticalAlignment.TOP);
        Map<CellStyle, CellStyle> pink = new HashMap<>();
        Cell n = s.getRow(0).createCell(13); n.setCellValue("Thông tin lỗi"); n.setCellStyle(head);
        s.setColumnWidth(13, 70 * 256);
        for (RowError re : res.errors()) {
            Row row = s.getRow(re.excelRow() - 1);
            Cell c = row.createCell(13); c.setCellValue(errorText(re.errors())); c.setCellStyle(msg);
            re.errors().values().stream().flatMap(List::stream).distinct().forEach(col -> {
                Cell x = row.getCell(col) == null ? row.createCell(col) : row.getCell(col);
                x.setCellStyle(pink.computeIfAbsent(x.getCellStyle(), st -> { CellStyle p = wb.createCellStyle(); p.cloneStyleFrom(st);
                    p.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0xFF, (byte) 0xC7, (byte) 0xCE}, null)); p.setFillPattern(FillPatternType.SOLID_FOREGROUND); return p; }));
            });
        }
        int sh = wb.getSheetIndex("HuongDan"); if (sh >= 0) wb.removeSheetAt(sh);   // file lỗi chỉ cần dữ liệu
    }

    // ============================================================ 2. Nhãn A5
    public record LabelOrder(String orderCode, LocalDateTime createdAt, String supplierName, String supplierAddress, String supplierPhone,
                             String receiverName, String receiverAddress, String receiverPhone,
                             String warehouseCode, String warehouseName, String warehouseAddress) {}

    public static XSSFWorkbook writeLabels(InputStream template, List<LabelOrder> orders, String publicUrl, LocalDateTime printedAt) throws Exception {
        XSSFWorkbook wb = new XSSFWorkbook(template);
        for (LabelOrder o : orders) {
            XSSFSheet s = wb.cloneSheet(0, o.orderCode());                         // tên sheet = mã đơn (15 ký tự, hợp lệ)
            Map<String, String> v = new HashMap<>();
            v.put("orderCode", o.orderCode()); v.put("createdAt", o.createdAt().format(DT)); v.put("printedAt", printedAt.format(DT));
            v.put("supplierName", o.supplierName()); v.put("supplierAddress", o.supplierAddress()); v.put("supplierPhone", o.supplierPhone());
            v.put("receiverName", o.receiverName()); v.put("receiverAddress", o.receiverAddress()); v.put("receiverPhone", o.receiverPhone());
            v.put("warehouseCode", o.warehouseCode()); v.put("warehouseName", o.warehouseName()); v.put("warehouseAddress", o.warehouseAddress());
            v.put("barcode", ""); v.put("qr", "");
            fill(s, v);
            XSSFDrawing dr = s.createDrawingPatriarch();
            // Code128: ô A3:F3, cách lề trái/phải 1 cm, trên/dưới 0,1 cm
            BitMatrix bc = new Code128Writer().encode(o.orderCode(), BarcodeFormat.CODE_128, 0, 120, Map.of(EncodeHintType.MARGIN, 10));
            picture(wb, dr, bc, 0, 2, 5, 2, Units.EMU_PER_CENTIMETER, Units.EMU_PER_CENTIMETER / 10, 2);
            // QR: ô E5:F8, nội dung = link trang chi tiết (AD-10), mức sửa lỗi M
            BitMatrix qr = new QRCodeWriter().encode(publicUrl + "/orders/" + o.orderCode(), BarcodeFormat.QR_CODE, 400, 400,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 1));
            picture(wb, dr, qr, 4, 4, 5, 7, Units.EMU_PER_CENTIMETER * 3 / 10, Units.EMU_PER_CENTIMETER / 10, 7);
            pageA5(s);
            wb.setPrintArea(wb.getSheetIndex(s), "$A$1:$F$20");                    // print area là defined name, clone không mang theo
        }
        wb.removeSheetAt(0);                                                       // bỏ sheet Template
        wb.setActiveSheet(0); wb.setSelectedTab(0);
        return wb;
    }
    /** NFR-06: A5 dọc, lề trên/dưới 1,9 cm, trái/phải 1,4 cm, header/footer 0,8 cm, vừa 1 trang. Đặt lại bằng code, không phụ thuộc clone. */
    static void pageA5(XSSFSheet s) {
        XSSFPrintSetup ps = s.getPrintSetup(); ps.setPaperSize(PrintSetup.A5_PAPERSIZE); ps.setLandscape(false);
        ps.setFitWidth((short) 1); ps.setFitHeight((short) 1); s.setFitToPage(true); s.setHorizontallyCenter(true);
        double cm = 1 / 2.54;
        s.setMargin(PageMargin.TOP, 1.9 * cm); s.setMargin(PageMargin.BOTTOM, 1.9 * cm);
        s.setMargin(PageMargin.LEFT, 1.4 * cm); s.setMargin(PageMargin.RIGHT, 1.4 * cm);
        s.setMargin(PageMargin.HEADER, 0.8 * cm); s.setMargin(PageMargin.FOOTER, 0.8 * cm);
    }
    static void picture(XSSFWorkbook wb, XSSFDrawing dr, BitMatrix m, int c1, int r1, int c2, int r2, int dx, int dy, int r2Last) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream(); MatrixToImageWriter.writeToStream(m, "PNG", png);
        int idx = wb.addPicture(png.toByteArray(), Workbook.PICTURE_TYPE_PNG);
        XSSFSheet s = dr.getSheet();
        int colW = (int) (s.getColumnWidthInPixels(c2) * Units.EMU_PER_PIXEL);
        int rowH = (int) (s.getRow(r2Last).getHeightInPoints() * Units.EMU_PER_POINT);
        XSSFClientAnchor a = new XSSFClientAnchor(dx, dy, colW - dx, rowH - dy, c1, r1, c2, r2);
        a.setAnchorType(ClientAnchor.AnchorType.MOVE_AND_RESIZE);
        dr.createPicture(a, idx);
    }
    /** Thay ${key} trong mọi ô chuỗi của sheet. */
    static void fill(Sheet s, Map<String, String> v) {
        for (Row r : s) for (Cell c : r) if (c.getCellType() == CellType.STRING) {
            String t = c.getStringCellValue(); if (!t.contains("${")) continue;
            for (var e : v.entrySet()) t = t.replace("${" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
            c.setBlank(); c.setCellValue(t);              // setBlank: bỏ <is> của ô inlineStr (template ghi từ openpyxl)
        }
    }

    // ============================================================ 3/4. Report01, Report02
    public enum PeriodType { DAY, MONTH }
    public record Header(PeriodType type, LocalDate from, LocalDate to, String exportedBy, LocalDateTime exportedAt) {}
    public record Wh(String code, String name) {}

    static Map<String, String> headerVars(Header h) {
        DateTimeFormatter f = h.type() == PeriodType.DAY ? D : M;
        return new HashMap<>(Map.of("periodType", h.type() == PeriodType.DAY ? "Ngày" : "Tháng", "from", h.from().format(f), "to", h.to().format(f),
                "exportedBy", h.exportedBy(), "exportedAt", h.exportedAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")),
                "periodHeader", h.type() == PeriodType.DAY ? "Ngày" : "Tháng"));
    }
    static String period(Header h, LocalDate p) { return p.format(h.type() == PeriodType.DAY ? D : M); }

    /** counts.get(whCode).get(period) = số đơn lưu kho (Q-RP-1). Hàng = kỳ, cột = kho. */
    public static XSSFWorkbook writeReport01(InputStream template, Header h, List<Wh> whs, List<LocalDate> periods, Map<String, Map<LocalDate, Long>> counts) throws IOException {
        XSSFWorkbook wb = new XSSFWorkbook(template); XSSFSheet s = wb.getSheet("BaoCao");
        Map<String, String> v = headerVars(h); v.put("warehouseCodes", String.join(", ", whs.stream().map(Wh::code).toList()));
        // style mẫu
        CellStyle hs = style(s, 7, 2), hn = style(s, 8, 2), no = style(s, 9, 0), pe = style(s, 9, 1), num = style(s, 9, 2), rt = style(s, 9, 3),
                tl = style(s, 10, 0), tb = style(s, 10, 1), tc = style(s, 10, 2), tg = style(s, 10, 3), ht = style(s, 7, 3);
        s.removeMergedRegion(findMerge(s, 7, 3));                                // D8:D9 "Tổng" sẽ dời sang phải
        clearRows(s, 7, 10);
        int n = whs.size(), totalCol = 2 + n, first = 9, last = first + periods.size() - 1, totalRow = last + 1;
        Row r8 = row(s, 7), r9 = row(s, 8);
        set(r8, 0, "STT", hs); set(r8, 1, v.get("periodHeader"), hs); set(r9, 0, null, hs); set(r9, 1, null, hs);
        for (int i = 0; i < n; i++) { set(r8, 2 + i, whs.get(i).code(), hs); set(r9, 2 + i, whs.get(i).name(), hn); }
        set(r8, totalCol, "Tổng", ht); set(r9, totalCol, null, ht);
        s.addMergedRegion(new CellRangeAddress(7, 8, totalCol, totalCol));
        for (int p = 0; p < periods.size(); p++) {
            Row r = row(s, first + p); set(r, 0, String.valueOf(p + 1), no); set(r, 1, period(h, periods.get(p)), pe);
            for (int i = 0; i < n; i++) num(r, 2 + i, counts.getOrDefault(whs.get(i).code(), Map.of()).getOrDefault(periods.get(p), 0L), num);
            formula(r, totalCol, "SUM(" + ref(first + p, 2) + ":" + ref(first + p, totalCol - 1) + ")", rt);
        }
        Row t = row(s, totalRow); set(t, 0, "Tổng", tl); set(t, 1, null, tb);
        for (int c = 2; c <= totalCol; c++) formula(t, c, "SUM(" + ref(first, c) + ":" + ref(last, c) + ")", c == totalCol ? tg : tc);
        fill(s, v);
        wb.setForceFormulaRecalculation(true);
        return wb;
    }

    public record Perf(long success, long failed, long[] ld) {}               // ld[0..4] = LD1..LD5 (Q-RP-2)
    public static XSSFWorkbook writeReport02(InputStream template, Header h, List<Wh> whs, List<LocalDate> periods,
                                             Map<String, Map<LocalDate, Perf>> data, Map<String, String> reasons) throws IOException {
        XSSFWorkbook wb = new XSSFWorkbook(template);
        for (Wh w : whs) {
            XSSFSheet s = wb.cloneSheet(0, w.code());                                // mỗi kho 1 sheet, tên = mã kho
            s.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE); s.getPrintSetup().setLandscape(true);   // clone không mang theo page setup
            s.setFitToPage(true); s.getPrintSetup().setFitWidth((short) 1); s.getPrintSetup().setFitHeight((short) 0);
            CellStyle no = style(s, 9, 0), pe = style(s, 9, 1), num = style(s, 9, 2), tot = style(s, 9, 4), rate = style(s, 9, 5),
                    tl = style(s, 10, 0), tb = style(s, 10, 1), ts = style(s, 10, 2), tr = style(s, 10, 5);
            clearRows(s, 9, 10);
            int first = 9, last = first + periods.size() - 1;
            for (int p = 0; p < periods.size(); p++) {
                Perf d = data.getOrDefault(w.code(), Map.of()).getOrDefault(periods.get(p), new Perf(0, 0, new long[5]));
                Row r = row(s, first + p); int x = first + p;
                set(r, 0, String.valueOf(p + 1), no); set(r, 1, period(h, periods.get(p)), pe);
                num(r, 2, d.success(), num); num(r, 3, d.failed(), num);
                formula(r, 4, ref(x, 2) + "+" + ref(x, 3), tot);
                formula(r, 5, "IF(" + ref(x, 4) + "=0,0," + ref(x, 2) + "/" + ref(x, 4) + ")", rate);
                for (int k = 0; k < 5; k++) num(r, 6 + k, d.ld()[k], num);
            }
            Row t = row(s, last + 1); set(t, 0, "Tổng", tl); set(t, 1, null, tb);
            for (int c : new int[]{2, 3, 4, 6, 7, 8, 9, 10}) formula(t, c, "SUM(" + ref(first, c) + ":" + ref(last, c) + ")", ts);
            formula(t, 5, "IF(" + ref(last + 1, 4) + "=0,0," + ref(last + 1, 2) + "/" + ref(last + 1, 4) + ")", tr);
            Map<String, String> v = headerVars(h); v.put("whCode", w.code()); v.put("whName", w.name());
            reasons.forEach((k, name) -> v.put("reason." + k, k + ": " + name));
            fill(s, v);
        }
        wb.removeSheetAt(0); wb.setActiveSheet(0); wb.setSelectedTab(0);
        wb.setForceFormulaRecalculation(true);
        return wb;
    }

    // ------------------------------------------------------------ tiện ích
    static CellStyle style(Sheet s, int r, int c) { return s.getRow(r).getCell(c).getCellStyle(); }
    static Row row(Sheet s, int r) { Row x = s.getRow(r); return x == null ? s.createRow(r) : x; }
    static void set(Row r, int c, String v, CellStyle st) { Cell x = r.createCell(c); if (v != null) x.setCellValue(v); x.setCellStyle(st); }
    static void num(Row r, int c, long v, CellStyle st) { Cell x = r.createCell(c); x.setCellValue(v); x.setCellStyle(st); }
    static void formula(Row r, int c, String f, CellStyle st) { Cell x = r.createCell(c); x.setCellFormula(f); x.setCellStyle(st); }
    static String ref(int r, int c) { return new CellReference(r, c).formatAsString(false); }
    static void clearRows(Sheet s, int from, int to) { for (int r = from; r <= to; r++) { Row x = s.getRow(r); if (x != null) s.removeRow(x); } }
    static int findMerge(Sheet s, int r, int c) { for (int i = 0; i < s.getNumMergedRegions(); i++) if (s.getMergedRegion(i).isInRange(r, c)) return i; return -1; }
}
