package com.hhl.wms.file;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Tạo file import cho test từ chính file mẫu của hệ thống. */
public final class ImportFiles {

    /** 12 giá trị B → M của 1 dòng hợp lệ. */
    public static final List<String> VALID_ROW =
            List.of(
                    "NCC Ví Dụ A",
                    "Số 1 đường Ví Dụ",
                    "0000000101",
                    "ncc-a@example.com",
                    "21.0465",
                    "105.8008",
                    "BNH Ví Dụ A",
                    "Số 2 đường Ví Dụ",
                    "0000000201",
                    "",
                    "21.045",
                    "105.792");

    private ImportFiles() {}

    /** {@code count} dòng hợp lệ, tên NCC lần lượt "NCC 1", "NCC 2"… để kiểm tra thứ tự. */
    public static byte[] valid(int count) {
        return edit(
                template(),
                sheet ->
                        IntStream.rangeClosed(1, count)
                                .forEach(i -> {
                                    fill(sheet, i, VALID_ROW);
                                    sheet.getRow(i).getCell(1).setCellValue("NCC " + i);
                                }));
    }

    /** Ghi 12 giá trị vào B → M của dòng {@code index} (từ 0; dòng 2 trong Excel = 1). */
    public static void fill(XSSFSheet sheet, int index, List<String> values) {
        XSSFRow row = sheet.getRow(index);
        if (row == null) {
            row = sheet.createRow(index);
        }
        for (int i = 0; i < values.size(); i++) {
            setText(row, i + 1, values.get(i));
        }
    }

    /**
     * Thay giá trị ô, giữ style. Phải tạo lại ô vì file mẫu lưu chữ kiểu {@code inlineStr}: với ô
     * đó {@code setCellValue} của POI vẫn giữ chữ cũ.
     */
    public static void setText(XSSFRow row, int col, String value) {
        XSSFCell old = row.getCell(col);
        XSSFCellStyle style = old == null ? null : old.getCellStyle(); // lấy trước, ô cũ sẽ bị xóa
        XSSFCell cell = row.createCell(col);
        cell.setCellStyle(style);
        cell.setCellValue(value);
    }

    public static byte[] edit(byte[] file, Consumer<XSSFSheet> change) {
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(file));
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            change.accept(wb.getSheetAt(0));
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public static byte[] template() {
        return resource("/templates/excel/INB_ImportData.xlsx");
    }

    /** File mẫu của thiết kế ở {@code docs/templates/samples/}. */
    public static byte[] sample(String name) {
        return resource("/import/" + name);
    }

    private static byte[] resource(String path) {
        try (InputStream in = ImportFiles.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
