package com.hhl.wms.file;

import static com.hhl.wms.file.LabelFiles.pictures;
import static com.hhl.wms.file.LabelFiles.scanCode128;
import static com.hhl.wms.file.LabelFiles.scanQr;
import static com.hhl.wms.file.LabelFiles.sheetNames;
import static com.hhl.wms.file.LabelFiles.text;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.hhl.wms.dto.label.LabelOrder;
import com.hhl.wms.dto.label.LabelOrder.Party;
import com.hhl.wms.dto.label.LabelOrder.Warehouse;
import com.hhl.wms.entity.OrderStatus;
import java.awt.Dimension;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.ss.util.ImageUtils;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** File nhãn, đọc lại bằng POI và quét lại bằng ZXing (test plan LB-01 → LB-03). */
class LabelWorkbookTest {

    private static final String URL = "https://wms.example.com";
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2026-12-07T09:40:00+07:00");
    private static final OffsetDateTime PRINTED = OffsetDateTime.parse("2026-12-29T14:30:59+07:00");
    private static final Party SUPPLIER =
            new Party("NCC Ví Dụ B", "Số 3 đường Ví Dụ, tỉnh Không Có Thật", "0000000102");
    private static final Party RECEIVER =
            new Party("BNH Ví Dụ B", "Số 4 đường Ví Dụ, tỉnh Không Có Thật", "0000000202");

    /** LB-01: thứ tự sheet là thứ tự chọn, không phải thứ tự mã; không còn sheet mẫu. */
    @Test
    void oneSheetPerOrderInGivenOrder() throws Exception {
        List<LabelOrder> orders =
                IntStream.of(7, 3, 10, 1, 9, 2, 8, 4, 6, 5).mapToObj(n -> order(n)).toList();
        try (XSSFWorkbook wb = export(orders)) {
            assertThat(sheetNames(wb))
                    .containsExactlyElementsOf(orders.stream().map(LabelOrder::orderCode).toList());
            // Nếu nhiều sheet cùng được chọn, Excel mở ở chế độ nhóm: sửa 1 sheet là sửa tất cả.
            assertThat(wb.getActiveSheetIndex()).isZero();
            assertThat(IntStream.range(0, 10).filter(i -> wb.getSheetAt(i).isSelected()))
                    .containsExactly(0);
        }
    }

    /** LB-02: đo trên mọi sheet, vì page setup không được chép khi clone (FL-05). */
    @Test
    void everySheetIsPrintedOnOneA5Page() throws Exception {
        try (XSSFWorkbook wb = export(List.of(order(1), order(2), order(3)))) {
            for (int i = 0; i < 3; i++) {
                XSSFSheet sheet = wb.getSheetAt(i);
                assertThat(sheet.getPrintSetup().getPaperSize()).isEqualTo(PrintSetup.A5_PAPERSIZE);
                assertThat(sheet.getPrintSetup().getLandscape()).isFalse();
                assertThat(sheet.getFitToPage()).isTrue();
                assertThat(sheet.getPrintSetup().getFitWidth()).isEqualTo((short) 1);
                assertThat(sheet.getPrintSetup().getFitHeight()).isEqualTo((short) 1);
                assertMargin(sheet, PageMargin.TOP, 1.9);
                assertMargin(sheet, PageMargin.BOTTOM, 1.9);
                assertMargin(sheet, PageMargin.LEFT, 1.4);
                assertMargin(sheet, PageMargin.RIGHT, 1.4);
                assertMargin(sheet, PageMargin.HEADER, 0.8);
                assertMargin(sheet, PageMargin.FOOTER, 0.8);
                assertThat(wb.getPrintArea(i)).endsWith("!$A$1:$F$20");
            }
        }
    }

    /** LB-03: mỗi sheet có đúng 2 ảnh của chính đơn đó. */
    @Test
    void barcodesScanBackToTheOrderOfTheSheet() throws Exception {
        try (XSSFWorkbook wb = export(List.of(order(41), order(3)))) {
            for (String code : List.of("DH-261207-00041", "DH-261207-00003")) {
                XSSFSheet sheet = wb.getSheet(code);
                assertThat(pictures(sheet)).hasSize(2);
                assertThat(scanCode128(sheet)).isEqualTo(code);
                assertThat(scanQr(sheet)).isEqualTo(URL + "/orders/" + code);
            }
        }
    }

    @Test
    void picturesHaveRealSizeAndAreNotDistorted() throws Exception {
        try (XSSFWorkbook wb = export(List.of(order(1)))) {
            List<XSSFPicture> pictures = pictures(wb.getSheetAt(0));
            assertSize(pictures.get(0), 10, 2, "A3", "F3");
            assertSize(pictures.get(1), 3.4, 3.4, "E5", "F8");
        }
    }

    @Test
    void textIsFilledFromTheOrder() throws Exception {
        try (XSSFWorkbook wb = export(List.of(order(2)))) {
            XSSFSheet s = wb.getSheetAt(0);
            assertThat(text(s, "A1")).isEqualTo("PHIẾU GIAO HÀNG");
            assertThat(text(s, "A2")).isEqualTo("Mã đơn: DH-261207-00002");
            assertThat(text(s, "B6")).isEqualTo(RECEIVER.name());
            assertThat(text(s, "B7")).isEqualTo(RECEIVER.address());
            assertThat(text(s, "B8")).isEqualTo(RECEIVER.phone());
            assertThat(text(s, "B11")).isEqualTo(SUPPLIER.name());
            assertThat(text(s, "B12")).isEqualTo(SUPPLIER.address());
            assertThat(text(s, "B13")).isEqualTo(SUPPLIER.phone());
            assertThat(text(s, "B16")).isEqualTo("K-HVT – Kho Hoàng Văn Thái");
            assertThat(text(s, "B17")).isEqualTo("Số 146 Hoàng Văn Thái, Hà Nội");
            assertThat(text(s, "A19")).isEqualTo("Ngày tạo đơn: 07/12/2026 09:40");
            assertThat(text(s, "D19")).isEqualTo("Ngày in: 29/12/2026 14:30");
            for (Row row : s) {
                for (Cell cell : row) {
                    assertThat(cell.toString()).doesNotContain("${");
                }
            }
        }
    }

    /**
     * Dữ liệu do người dùng nhập phải in ra nguyên văn, không bị hiểu là placeholder / công thức.
     */
    @Test
    void customerDataIsNeverInterpreted() throws Exception {
        Party tricky = new Party("${supplierPhone}", "=1+1", "0000000103");
        Party other = new Party("A&B <\"$1\"> \\", "@SUM(A1)", "0000000102");
        try (XSSFWorkbook wb = export(List.of(order(1, other, tricky)))) {
            XSSFSheet s = wb.getSheetAt(0);
            assertThat(text(s, "B6")).isEqualTo("${supplierPhone}");
            assertThat(text(s, "B7")).isEqualTo("=1+1");
            assertThat(text(s, "B11")).isEqualTo("A&B <\"$1\"> \\");
            assertThat(text(s, "B12")).isEqualTo("@SUM(A1)");
            for (Row row : s) {
                for (Cell cell : row) {
                    assertThat(cell.getCellType()).isNotEqualTo(CellType.FORMULA);
                }
            }
        }
    }

    /** Tên 50, địa chỉ 200 ký tự: dòng cao thêm để không mất chữ, ảnh vẫn đúng cỡ và quét được. */
    @Test
    void longTextGetsTallerRows() throws Exception {
        Party longest = new Party("VÍ DỤ X ".repeat(6), "ĐƯỜNG VÍ DỤ ".repeat(16), "0000000103");
        try (XSSFWorkbook wb = export(List.of(order(1), order(2, longest, longest)))) {
            XSSFSheet normal = wb.getSheetAt(0);
            XSSFSheet tall = wb.getSheetAt(1);
            for (int row : new int[] {5, 6, 10, 11}) { // tên, địa chỉ BNH rồi NCC (dòng từ 0)
                assertThat(height(tall, row)).isGreaterThan(height(normal, row));
            }
            assertThat(height(tall, 7)).isEqualTo(height(normal, 7)); // SĐT giữ nguyên
            assertSize(pictures(tall).get(1), 3.4, 3.4, "E5", "F8");
            assertThat(scanQr(tall)).endsWith("/orders/DH-261207-00002");
        }
    }

    /** Nhãn bình thường giữ đúng chiều cao dòng của template. */
    @Test
    void shortTextKeepsTheTemplateLayout() throws Exception {
        try (XSSFWorkbook wb = export(List.of(order(1)))) {
            XSSFSheet s = wb.getSheetAt(0);
            assertThat(IntStream.range(0, 20).mapToObj(r -> (int) height(s, r)))
                    .containsExactly(
                            26, 22, 62, 6, 18, 18, 60, 18, 6, 18, 18, 46, 18, 6, 18, 18, 32, 6, 18,
                            16);
        }
    }

    private static XSSFWorkbook export(List<LabelOrder> orders) throws Exception {
        return LabelFiles.open(LabelWorkbook.write(orders, URL, PRINTED));
    }

    private static LabelOrder order(int n) {
        return order(n, SUPPLIER, RECEIVER);
    }

    private static LabelOrder order(int n, Party supplier, Party receiver) {
        return new LabelOrder(
                "DH-261207-%05d".formatted(n),
                OrderStatus.STORED,
                CREATED,
                supplier,
                receiver,
                new Warehouse("K-HVT", "Kho Hoàng Văn Thái", "Số 146 Hoàng Văn Thái, Hà Nội"));
    }

    private static float height(XSSFSheet sheet, int row) {
        return sheet.getRow(row).getHeightInPoints();
    }

    private static void assertMargin(XSSFSheet sheet, PageMargin margin, double cm) {
        assertThat(sheet.getMargin(margin) * 2.54).isCloseTo(cm, within(0.001));
    }

    /** Ảnh đúng kích thước trên giấy (cm) và nằm giữa vùng ô {@code from:to}. */
    private static void assertSize(
            XSSFPicture picture, double width, double height, String from, String to) {
        Dimension size = ImageUtils.getDimensionFromAnchor(picture);
        assertThat(size.getWidth() / Units.EMU_PER_CENTIMETER).isCloseTo(width, within(0.05));
        assertThat(size.getHeight() / Units.EMU_PER_CENTIMETER).isCloseTo(height, within(0.05));

        XSSFSheet s = picture.getSheet();
        XSSFClientAnchor a = picture.getClientAnchor();
        CellReference first = new CellReference(from);
        CellReference last = new CellReference(to);
        double left = columns(s, first.getCol(), a.getCol1()) + a.getDx1();
        double right = columns(s, a.getCol2(), last.getCol() + 1) - a.getDx2();
        double top = rows(s, first.getRow(), a.getRow1()) + a.getDy1();
        double bottom = rows(s, a.getRow2(), last.getRow() + 1) - a.getDy2();
        assertThat(left).isPositive().isCloseTo(right, within(100.0)); // EMU, chỉ sai do làm tròn
        assertThat(top).isPositive().isCloseTo(bottom, within(100.0));
    }

    /** Tổng bề rộng (EMU) các cột {@code from} đến trước {@code to}. */
    private static double columns(XSSFSheet s, int from, int to) {
        return IntStream.range(from, to).mapToDouble(s::getColumnWidthInPixels).sum()
                * Units.EMU_PER_PIXEL;
    }

    private static double rows(XSSFSheet s, int from, int to) {
        return IntStream.range(from, to).mapToDouble(r -> height(s, r)).sum() * Units.EMU_PER_POINT;
    }
}
