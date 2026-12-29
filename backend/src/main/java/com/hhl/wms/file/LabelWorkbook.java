package com.hhl.wms.file;

import com.hhl.wms.dto.label.LabelOrder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.IntToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.ClientAnchor.AnchorType;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFPrintSetup;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ClassPathResource;

/**
 * File nhãn {@code Labels_yyyyMMdd.xlsx} (thiết kế 2.10.4): mỗi đơn 1 sheet A5 clone từ {@code
 * LabelTemp.xlsx}.
 *
 * <p>Vị trí chữ và ảnh lấy theo placeholder trong template, nên đổi giao diện nhãn chỉ cần sửa
 * template (FL-02). Mỗi lần gọi mở một workbook riêng nên nhiều người xuất cùng lúc không ảnh hưởng
 * nhau.
 */
public final class LabelWorkbook {

    private static final String TEMPLATE = "templates/excel/LabelTemp.xlsx";
    private static final String PRINT_AREA = "$A$1:$F$20";
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{(\\w+)}");
    private static final String BARCODE_CELL = "${barcode}";
    private static final String QR_CELL = "${qr}";

    // Kích thước ảnh trên giấy. EMU là đơn vị độ dài của file Office: 360.000 EMU = 1 cm.
    private static final long BARCODE_WIDTH = 10L * Units.EMU_PER_CENTIMETER;
    private static final long BARCODE_HEIGHT = 2L * Units.EMU_PER_CENTIMETER;
    private static final long QR_SIZE = 34L * Units.EMU_PER_CENTIMETER / 10;

    private LabelWorkbook() {}

    /**
     * Ghi nhãn theo đúng thứ tự {@code orders}.
     *
     * @param publicUrl địa chỉ web, không có {@code /} ở cuối; QR = {@code publicUrl/orders/{mã}}
     */
    public static byte[] write(
            List<LabelOrder> orders, String publicUrl, OffsetDateTime printedAt) {
        try (InputStream template = new ClassPathResource(TEMPLATE).getInputStream();
                XSSFWorkbook workbook = new XSSFWorkbook(template)) {
            discardPageSetup(workbook.getSheetAt(0));
            for (LabelOrder order : orders) {
                addSheet(workbook, order, publicUrl, printedAt);
            }
            workbook.removeSheetAt(0); // sheet mẫu
            workbook.setActiveSheet(0);
            workbook.setSelectedTab(0);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot write the label file", ex);
        }
    }

    /**
     * Bỏ khổ giấy của sheet mẫu. {@code cloneSheet} của POI không chép được phần này và ghi 1 dòng
     * WARN cho mỗi nhãn; {@link #setUpPage} sẽ đặt lại cho từng sheet.
     */
    private static void discardPageSetup(XSSFSheet template) {
        if (template.getCTWorksheet().isSetPageSetup()) {
            template.getCTWorksheet().unsetPageSetup();
        }
    }

    private static void addSheet(
            XSSFWorkbook workbook, LabelOrder order, String publicUrl, OffsetDateTime printedAt) {
        String code = order.orderCode();
        XSSFSheet sheet = workbook.cloneSheet(0, code);
        CellRangeAddress barcodeArea = takeImageArea(sheet, BARCODE_CELL);
        CellRangeAddress qrArea = takeImageArea(sheet, QR_CELL);
        fillText(sheet, values(order, printedAt));
        growRowsToFitText(sheet);

        // Đặt ảnh sau cùng, vì vị trí ảnh tính theo chiều cao dòng đã chốt.
        double barcodeRatio = (double) BARCODE_WIDTH / BARCODE_HEIGHT;
        addPicture(
                sheet,
                BarcodeImages.code128(code, barcodeRatio),
                barcodeArea,
                BARCODE_WIDTH,
                BARCODE_HEIGHT);
        addPicture(
                sheet, BarcodeImages.qr(publicUrl + "/orders/" + code), qrArea, QR_SIZE, QR_SIZE);
        setUpPage(sheet);
        workbook.setPrintArea(workbook.getSheetIndex(sheet), PRINT_AREA);
    }

    private static Map<String, String> values(LabelOrder o, OffsetDateTime printedAt) {
        return Map.ofEntries(
                Map.entry("orderCode", o.orderCode()),
                Map.entry("createdAt", o.createdAt().format(DATE_TIME)),
                Map.entry("printedAt", printedAt.format(DATE_TIME)),
                Map.entry("receiverName", o.receiver().name()),
                Map.entry("receiverAddress", o.receiver().address()),
                Map.entry("receiverPhone", o.receiver().phone()),
                Map.entry("supplierName", o.supplier().name()),
                Map.entry("supplierAddress", o.supplier().address()),
                Map.entry("supplierPhone", o.supplier().phone()),
                Map.entry("warehouseCode", o.warehouse().code()),
                Map.entry("warehouseName", o.warehouse().name()),
                Map.entry("warehouseAddress", o.warehouse().address()));
    }

    /**
     * Thay {@code ${tên}} bằng dữ liệu, <b>một lượt duy nhất</b> trên chữ của template. Nếu thay
     * lần lượt từng tên thì khách tên {@code "${supplierPhone}"} sẽ bị thay tiếp thành SĐT của NCC.
     *
     * <p>Luôn ghi ô kiểu chuỗi, nên dữ liệu bắt đầu bằng {@code =} chỉ là chữ, Excel không chạy
     * thành công thức.
     */
    private static void fillText(XSSFSheet sheet, Map<String, String> values) {
        for (Row row : sheet) {
            for (Cell cell : row) {
                if (cell.getCellType() != CellType.STRING) {
                    continue;
                }
                String text = cell.getStringCellValue();
                String filled =
                        PLACEHOLDER
                                .matcher(text)
                                .replaceAll(
                                        m -> Matcher.quoteReplacement(valueOf(m.group(1), values)));
                if (!filled.equals(text)) {
                    setText(cell, filled);
                }
            }
        }
    }

    private static String valueOf(String name, Map<String, String> values) {
        String value = values.get(name);
        if (value == null) {
            throw new IllegalStateException("Unknown placeholder in " + TEMPLATE + ": " + name);
        }
        return value;
    }

    private static void setText(Cell cell, String text) {
        cell.setBlank(); // template lưu chữ dạng inlineStr; không xóa trước thì ô giữ cả chữ cũ
        cell.setCellValue(text);
    }

    /** Vùng ô chứa placeholder ảnh; xóa placeholder để nó không in ra dưới ảnh. */
    private static CellRangeAddress takeImageArea(XSSFSheet sheet, String placeholder) {
        for (Row row : sheet) {
            for (Cell cell : row) {
                if (cell.getCellType() == CellType.STRING
                        && placeholder.equals(cell.getStringCellValue())) {
                    cell.setBlank();
                    return areaOf(sheet, cell);
                }
            }
        }
        throw new IllegalStateException("Missing " + placeholder + " in " + TEMPLATE);
    }

    /** Vùng gộp chứa ô, hoặc chính ô đó nếu không gộp. */
    private static CellRangeAddress areaOf(XSSFSheet sheet, Cell cell) {
        return sheet.getMergedRegions().stream()
                .filter(r -> r.isInRange(cell))
                .findFirst()
                .orElseGet(() ->
                        new CellRangeAddress(
                                cell.getRowIndex(),
                                cell.getRowIndex(),
                                cell.getColumnIndex(),
                                cell.getColumnIndex()));
    }

    /**
     * Tăng chiều cao dòng khi chữ dài hơn chỗ template chừa sẵn (tên 50, địa chỉ 200 ký tự). Excel
     * không tự tăng dòng có ô gộp, nên phần chữ thừa sẽ bị cắt mất khi in. Trang đặt "vừa 1 trang"
     * nên nhãn cao thêm thì được thu nhỏ, không tràn sang trang 2.
     */
    private static void growRowsToFitText(XSSFSheet sheet) {
        for (Row r : sheet) {
            XSSFRow row = (XSSFRow) r;
            for (Cell cell : row) {
                if (cell.getCellType() != CellType.STRING || !cell.getCellStyle().getWrapText()) {
                    continue;
                }
                CellRangeAddress area = areaOf(sheet, cell);
                XSSFFont font = sheet.getWorkbook().getFontAt(cell.getCellStyle().getFontIndex());
                double width =
                        (double) size(area.getFirstColumn(), area.getLastColumn(), widths(sheet))
                                / Units.EMU_PER_POINT;
                float height =
                        (float)
                                TextFit.height(
                                        cell.getStringCellValue(),
                                        width,
                                        font.getFontHeightInPoints(),
                                        font.getBold());
                if (height > row.getHeightInPoints()) {
                    row.setHeightInPoints(height);
                }
            }
        }
    }

    /**
     * Đặt ảnh đúng kích thước thật vào giữa vùng ô. Không kéo ảnh theo vùng ô như cách thường làm:
     * QR sẽ méo thành hình chữ nhật, khó quét.
     */
    private static void addPicture(
            XSSFSheet sheet, byte[] png, CellRangeAddress area, long width, long height) {
        int firstCol = area.getFirstColumn();
        int firstRow = area.getFirstRow();
        IntToLongFunction widths = widths(sheet);
        IntToLongFunction heights = heights(sheet);
        long left = (size(firstCol, area.getLastColumn(), widths) - width) / 2;
        long top = (size(firstRow, area.getLastRow(), heights) - height) / 2;

        Marker x1 = Marker.at(firstCol, left, widths);
        Marker y1 = Marker.at(firstRow, top, heights);
        Marker x2 = Marker.at(firstCol, left + width, widths);
        Marker y2 = Marker.at(firstRow, top + height, heights);
        XSSFClientAnchor anchor =
                new XSSFClientAnchor(
                        x1.offset, y1.offset, x2.offset, y2.offset, x1.index, y1.index, x2.index,
                        y2.index);
        anchor.setAnchorType(AnchorType.MOVE_DONT_RESIZE);
        int picture = sheet.getWorkbook().addPicture(png, Workbook.PICTURE_TYPE_PNG);
        sheet.createDrawingPatriarch().createPicture(anchor, picture);
    }

    /**
     * Trang in theo NFR-06. {@code cloneSheet} của POI không mang theo khổ giấy, lề và vùng in của
     * sheet mẫu nên phải đặt lại (FL-05).
     */
    private static void setUpPage(XSSFSheet sheet) {
        XSSFPrintSetup page = sheet.getPrintSetup();
        page.setPaperSize(PrintSetup.A5_PAPERSIZE);
        page.setLandscape(false);
        page.setFitWidth((short) 1);
        page.setFitHeight((short) 1);
        sheet.setFitToPage(true);
        sheet.setHorizontallyCenter(true);
        sheet.setMargin(PageMargin.TOP, inches(1.9));
        sheet.setMargin(PageMargin.BOTTOM, inches(1.9));
        sheet.setMargin(PageMargin.LEFT, inches(1.4));
        sheet.setMargin(PageMargin.RIGHT, inches(1.4));
        sheet.setMargin(PageMargin.HEADER, inches(0.8));
        sheet.setMargin(PageMargin.FOOTER, inches(0.8));
    }

    private static double inches(double cm) {
        return cm / 2.54;
    }

    private static IntToLongFunction widths(XSSFSheet sheet) {
        return col -> Math.round(sheet.getColumnWidthInPixels(col) * Units.EMU_PER_PIXEL);
    }

    private static IntToLongFunction heights(XSSFSheet sheet) {
        return row -> {
            XSSFRow r = sheet.getRow(row);
            float points = r == null ? sheet.getDefaultRowHeightInPoints() : r.getHeightInPoints();
            return Math.round((double) points * Units.EMU_PER_POINT);
        };
    }

    /** Tổng kích thước (EMU) các cột hoặc dòng từ {@code first} đến {@code last}. */
    private static long size(int first, int last, IntToLongFunction sizeOf) {
        long total = 0;
        for (int i = first; i <= last; i++) {
            total += sizeOf.applyAsLong(i);
        }
        return total;
    }

    /** Điểm neo ảnh của Excel: cột (hoặc dòng) thứ mấy và cách mép đầu của nó bao nhiêu EMU. */
    private record Marker(int index, int offset) {

        /** Đổi khoảng cách tính từ mép đầu của {@code first} thành điểm neo. */
        static Marker at(int first, long distance, IntToLongFunction sizeOf) {
            int index = first;
            long rest = Math.max(0, distance);
            while (rest >= sizeOf.applyAsLong(index)) {
                rest -= sizeOf.applyAsLong(index);
                index++;
            }
            return new Marker(index, (int) rest);
        }
    }
}
