package com.hhl.wms.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.hhl.wms.common.validation.OrderFieldError;
import com.hhl.wms.common.validation.OrderInputValidator;
import com.hhl.wms.file.ImportWorkbook.ImportRow;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Đọc file import (2.10.2) và ghi file lỗi (2.10.3). */
class ImportWorkbookTest {

    @Test
    void headersMatchTheDesign() {
        assertThat(ImportWorkbook.HEADERS)
                .containsExactly(
                        "STT",
                        "Tên NCC",
                        "Địa chỉ NCC",
                        "SĐT NCC",
                        "Email NCC",
                        "Vĩ độ NCC",
                        "Kinh độ NCC",
                        "Tên BNH",
                        "Địa chỉ BNH",
                        "SĐT BNH",
                        "Email BNH",
                        "Vĩ độ BNH",
                        "Kinh độ BNH");
    }

    @Test
    void readsSampleFileKeepingLeadingZeroAndPrecision() throws Exception {
        List<ImportRow> rows = read(ImportFiles.sample("INB_ImportData_sample_ok.xlsx"));

        assertThat(rows).extracting(ImportRow::index).containsExactly(1, 2, 3, 4);
        assertThat(rows.get(0).supplier().phone()).isEqualTo("0933444555");
        assertThat(rows.get(1).supplier().email()).isEmpty();
        assertThat(rows.get(1).receiver().latitude()).isEqualTo("21.028761501460578");
        // Ô này trong file là kiểu số.
        assertThat(rows.get(1).receiver().longitude()).isEqualTo("105.7766");
        // Dòng 3, 4 là dữ liệu giả, SĐT toàn số 0 ở đầu cũng phải giữ đủ.
        assertThat(rows.get(2).receiver().phone()).isEqualTo("0000000201");
        assertThat(rows)
                .allSatisfy(r ->
                        assertThat(OrderInputValidator.validate(r.supplier(), r.receiver()))
                                .isEmpty());
    }

    @Test
    void readsNumberAndFormulaCellsWithoutDisplayFormat() throws Exception {
        byte[] file =
                ImportFiles.edit(
                        ImportFiles.valid(1),
                        sheet -> {
                            var row = sheet.getRow(1);
                            row.getCell(3).setCellValue(912345678d);
                            row.getCell(5).setCellValue(21d);
                            row.getCell(6).setCellValue(-0.0000001d);
                            row.getCell(7).setCellFormula("\"Lê \"&\"An\"");
                            row.getCell(8).setCellFormula("NA()");
                            sheet.getWorkbook()
                                    .getCreationHelper()
                                    .createFormulaEvaluator()
                                    .evaluateAll();
                        });

        ImportRow row = read(file).getFirst();
        assertThat(row.supplier().phone()).isEqualTo("912345678");
        assertThat(row.supplier().latitude()).isEqualTo("21");
        assertThat(row.supplier().longitude()).isEqualTo("-0.0000001");
        assertThat(row.receiver().name()).isEqualTo("Lê An");
        assertThat(row.receiver().address()).isEqualTo("#N/A");
    }

    @Test
    void skipsBlankRowsAndRowsWithOnlyStt() throws Exception {
        byte[] file =
                ImportFiles.edit(
                        ImportFiles.valid(1),
                        sheet -> {
                            sheet.getRow(2).getCell(0).setCellValue("2");
                            sheet.getRow(3).getCell(1).setCellValue(" \u00A0 ");
                            ImportFiles.fill(sheet, 4, ImportFiles.VALID_ROW);
                        });
        assertThat(read(file)).extracting(ImportRow::index).containsExactly(1, 4);
    }

    @Test
    void rejectsUnreadableFiles() throws Exception {
        assertInvalid(new byte[0]);
        assertInvalid("not an excel file".getBytes(StandardCharsets.UTF_8));
        try (HSSFWorkbook xls = new HSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            xls.createSheet();
            xls.write(out);
            assertInvalid(out.toByteArray()); // file .xls cũ đổi đuôi thành .xlsx
        }
    }

    @Test
    void rejectsWrongHeader() {
        assertInvalid(
                ImportFiles.edit(
                        ImportFiles.valid(1),
                        s -> ImportFiles.setText(s.getRow(0), 3, "Điện thoại NCC")));
        assertInvalid(ImportFiles.edit(ImportFiles.valid(1), s -> s.removeRow(s.getRow(0))));
    }

    @Test
    void rejectsZipBomb() throws Exception {
        byte[] bomb = withInflatedSheet(ImportFiles.valid(1), 30 * 1024 * 1024);
        assertThat(bomb.length).isLessThan(5 * 1024 * 1024);
        assertInvalid(bomb);
    }

    /** Cột N phải khớp từng chữ với file mẫu INB_ImportError_20261207.xlsx của thiết kế. */
    @Test
    void errorFileMatchesTheDesignSample() throws Exception {
        byte[] result = writeErrors(ImportFiles.sample("INB_ImportData_sample_error.xlsx"));

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(result))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            XSSFSheet sheet = wb.getSheet("DuLieu");
            assertThat(text(sheet, 0, 13)).isEqualTo("Thông tin lỗi");
            assertThat(text(sheet, 1, 13)).isEmpty();
            assertThat(text(sheet, 2, 13))
                    .isEqualTo(
                            "Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); "
                                    + "Chuỗi chỉ bao gồm số(SĐT BNH); "
                                    + "Thông tin không đúng định dạng(Email NCC); "
                                    + "Số vượt quá giá trị tối đa(Vĩ độ BNH)");
            assertThat(text(sheet, 3, 13)).isEmpty();
            assertThat(text(sheet, 4, 13))
                    .isEqualTo(
                            "Thông tin bắt buộc nhập(SĐT NCC); "
                                    + "Thông tin không đúng định dạng(Vĩ độ NCC); "
                                    + "Số nhỏ hơn giá trị tối thiểu(Kinh độ NCC)");

            // Giữ giá trị và định dạng Text; chỉ ô lỗi được tô hồng.
            XSSFCell badPhone = sheet.getRow(2).getCell(9);
            assertThat(badPhone.getStringCellValue()).isEqualTo("09123abc");
            assertThat(badPhone.getCellStyle().getDataFormatString()).isEqualTo("@");
            assertThat(isPink(badPhone)).isTrue();
            assertThat(isPink(sheet.getRow(4).getCell(3))).isTrue(); // ô bắt buộc bị trống
            assertThat(isPink(sheet.getRow(2).getCell(3))).isFalse();
            assertThat(isPink(sheet.getRow(1).getCell(1))).isFalse();
        }
    }

    /** Người dùng sửa trên file lỗi rồi import lại: ô đã sửa không được còn dấu lỗi cũ. */
    @Test
    void reimportedErrorFileDropsOldMarks() throws Exception {
        byte[] first = writeErrors(ImportFiles.sample("INB_ImportData_sample_error.xlsx"));
        byte[] halfFixed =
                ImportFiles.edit(first, s -> ImportFiles.fill(s, 2, ImportFiles.VALID_ROW));

        byte[] second = writeErrors(halfFixed);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(second))) {
            XSSFSheet sheet = wb.getSheetAt(0);
            assertThat(text(sheet, 2, 13)).isEmpty();
            assertThat(isPink(sheet.getRow(2).getCell(9))).isFalse();
            assertThat(sheet.getRow(2).getCell(9).getCellStyle().getDataFormatString())
                    .isEqualTo("@");
            assertThat(text(sheet, 4, 13)).startsWith("Thông tin bắt buộc nhập(SĐT NCC)");
            assertThat(isPink(sheet.getRow(4).getCell(3))).isTrue();
        }
    }

    private static List<ImportRow> read(byte[] file) throws Exception {
        try (ImportWorkbook wb = ImportWorkbook.open(new ByteArrayInputStream(file))) {
            return wb.readRows();
        }
    }

    private static byte[] writeErrors(byte[] file) throws Exception {
        try (ImportWorkbook wb = ImportWorkbook.open(new ByteArrayInputStream(file))) {
            Map<Integer, List<OrderFieldError>> errors = new HashMap<>();
            for (ImportRow row : wb.readRows()) {
                List<OrderFieldError> e =
                        OrderInputValidator.validate(row.supplier(), row.receiver());
                if (!e.isEmpty()) {
                    errors.put(row.index(), e);
                }
            }
            return wb.writeErrors(errors);
        }
    }

    private static void assertInvalid(byte[] file) {
        assertThatExceptionOfType(InvalidImportFileException.class).isThrownBy(() -> read(file));
    }

    private static String text(XSSFSheet sheet, int row, int col) {
        XSSFCell cell = sheet.getRow(row).getCell(col);
        return cell == null || cell.getCellType() == CellType.BLANK
                ? ""
                : cell.getStringCellValue();
    }

    private static boolean isPink(XSSFCell cell) {
        var style = cell.getCellStyle();
        var color = style.getFillForegroundColorColor();
        return style.getFillPattern() == FillPatternType.SOLID_FOREGROUND
                && color != null
                && "FFFFC7CE".equals(color.getARGBHex());
    }

    /** Chèn rất nhiều khoảng trắng vào XML của sheet: nén còn vài chục KB, bung ra rất lớn. */
    private static byte[] withInflatedSheet(byte[] xlsx, int padding) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(xlsx));
                ZipOutputStream zip = new ZipOutputStream(out)) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                zip.putNextEntry(new ZipEntry(e.getName()));
                in.transferTo(zip);
                if (e.getName().endsWith("sheet1.xml")) {
                    zip.write(" ".repeat(padding).getBytes(StandardCharsets.US_ASCII));
                }
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
