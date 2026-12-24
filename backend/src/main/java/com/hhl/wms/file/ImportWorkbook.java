package com.hhl.wms.file;

import com.hhl.wms.common.Texts;
import com.hhl.wms.common.validation.OrderFieldError;
import com.hhl.wms.common.validation.PartyField;
import com.hhl.wms.common.validation.PartyInput;
import com.hhl.wms.common.validation.PartyRole;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.SheetVisibility;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * File import {@code INB_ImportData.xlsx} (thiết kế 2.10.2) và file lỗi sinh từ chính nó (2.10.3).
 *
 * <p>Chỉ lo phần Excel: mở file, đọc dòng, ghi cột lỗi. Quy tắc nghiệp vụ nằm ở {@code
 * ImportService}. Dùng xong phải {@link #close()}.
 */
public final class ImportWorkbook implements AutoCloseable {

    public static final String ERROR_HEADER = "Thông tin lỗi";

    /** 13 tiêu đề A → M: STT, 6 cột NCC, 6 cột BNH. Cũng là tên cột dùng trong "Thông tin lỗi". */
    static final List<String> HEADERS = headers();

    /** Cột N, ngay sau 13 cột dữ liệu. */
    static final int ERROR_COLUMN = HEADERS.size();

    /** Nền hồng #FFC7CE của ô lỗi (kèm alpha FF). */
    private static final byte[] PINK = {(byte) 0xFF, (byte) 0xFF, (byte) 0xC7, (byte) 0xCE};

    private static final int ERROR_COLUMN_WIDTH = 70 * 256; // đơn vị POI: 1/256 ký tự

    /** Kích thước tối đa của 1 file con sau khi giải nén. 1.000 dòng thật chỉ khoảng 1 MB. */
    private static final long MAX_UNZIPPED_ENTRY = 20L * 1024 * 1024;

    static {
        // .xlsx là file zip: vài MB có thể bung ra hàng trăm MB XML và làm cạn heap (zip bomb).
        // Mặc định của POI cho phép tới 4 GB mỗi entry, quá rộng với file import.
        ZipSecureFile.setMaxEntrySize(MAX_UNZIPPED_ENTRY);
    }

    /** 1 dòng dữ liệu. {@code index} là chỉ số dòng của POI (từ 0; dòng 2 trong Excel = 1). */
    public record ImportRow(int index, PartyInput supplier, PartyInput receiver) {}

    private final XSSFWorkbook workbook;
    private final XSSFSheet sheet;

    private ImportWorkbook(XSSFWorkbook workbook) {
        this.workbook = workbook;
        this.sheet = workbook.getSheetAt(0);
    }

    /**
     * Mở file và kiểm tra dòng tiêu đề.
     *
     * @throws InvalidImportFileException file hỏng, không phải {@code .xlsx} hoặc sai tiêu đề
     */
    public static ImportWorkbook open(InputStream in) throws InvalidImportFileException {
        XSSFWorkbook workbook = null;
        try {
            workbook = new XSSFWorkbook(in);
            ImportWorkbook file = new ImportWorkbook(workbook);
            if (!file.hasValidHeader()) {
                throw new InvalidImportFileException("Header row does not match the template");
            }
            return file;
        } catch (IOException | RuntimeException ex) {
            // POI báo file hỏng bằng nhiều loại exception không cùng cha (IOException,
            // POIXMLException, NotOfficeXmlFileException…), nên phải bắt chung.
            closeQuietly(workbook);
            throw new InvalidImportFileException("Cannot read the workbook", ex);
        } catch (InvalidImportFileException ex) {
            closeQuietly(workbook);
            throw ex;
        }
    }

    /** Các dòng có dữ liệu, từ dòng 2. Dòng trống hoàn toàn (B → M) bị bỏ qua. */
    public List<ImportRow> readRows() {
        List<ImportRow> rows = new ArrayList<>();
        for (Row row : sheet) {
            if (row.getRowNum() == 0) {
                continue;
            }
            PartyInput supplier = readParty((XSSFRow) row, PartyRole.SUPPLIER);
            PartyInput receiver = readParty((XSSFRow) row, PartyRole.RECEIVER);
            if (!isBlank(supplier) || !isBlank(receiver)) {
                rows.add(new ImportRow(row.getRowNum(), supplier, receiver));
            }
        }
        return rows;
    }

    /**
     * Ghi lỗi lên chính file đã upload: thêm cột N, tô hồng ô lỗi, bỏ các sheet khác. Giá trị và
     * định dạng người dùng nhập được giữ nguyên.
     *
     * <p>File upload có thể là file lỗi lần trước đã sửa một phần, nên dấu vết cũ (cột N, nền hồng)
     * được xóa ở những ô không còn lỗi.
     *
     * @param errorsByRow lỗi theo {@link ImportRow#index()}; dòng hợp lệ không có trong map
     */
    public byte[] writeErrors(Map<Integer, List<OrderFieldError>> errorsByRow) throws IOException {
        keepOnlyDataSheet();
        XSSFRow header = sheet.getRow(0);
        XSSFCell errorHeader = header.createCell(ERROR_COLUMN);
        errorHeader.setCellValue(ERROR_HEADER);
        errorHeader.setCellStyle(header.getCell(ERROR_COLUMN - 1).getCellStyle());
        sheet.setColumnWidth(ERROR_COLUMN, ERROR_COLUMN_WIDTH);

        CellPainter painter = new CellPainter(workbook);
        XSSFCellStyle messageStyle = messageStyle();
        for (Row r : sheet) {
            if (r.getRowNum() == 0) {
                continue;
            }
            XSSFRow row = (XSSFRow) r;
            clearOldMarks(row, painter);
            List<OrderFieldError> errors = errorsByRow.get(row.getRowNum());
            if (errors == null) {
                continue;
            }
            for (OrderFieldError e : errors) {
                painter.highlight(
                        row.getCell(
                                columnOf(e.role(), e.field()),
                                Row.MissingCellPolicy.CREATE_NULL_AS_BLANK));
            }
            XSSFCell message = row.createCell(ERROR_COLUMN);
            message.setCellValue(ImportErrorText.of(errors));
            message.setCellStyle(messageStyle);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        workbook.write(out);
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        workbook.close();
    }

    /** Cột (từ 0) của 1 field: NCC ở B → G, BNH ở H → M, theo đúng thứ tự {@link PartyField}. */
    static int columnOf(PartyRole role, PartyField field) {
        return 1 + role.ordinal() * PartyField.values().length + field.ordinal();
    }

    private static List<String> headers() {
        List<String> names = new ArrayList<>(List.of("STT"));
        for (PartyRole role : PartyRole.values()) {
            for (PartyField field : PartyField.values()) {
                names.add(field.label() + " " + role.label());
            }
        }
        return List.copyOf(names);
    }

    private boolean hasValidHeader() {
        XSSFRow header = sheet.getRow(0);
        if (header == null) {
            return false;
        }
        for (int col = 0; col < HEADERS.size(); col++) {
            if (!HEADERS.get(col).equals(readText(header.getCell(col)))) {
                return false;
            }
        }
        return true;
    }

    private static PartyInput readParty(XSSFRow row, PartyRole role) {
        return new PartyInput(
                readText(row.getCell(columnOf(role, PartyField.NAME))),
                readText(row.getCell(columnOf(role, PartyField.ADDRESS))),
                readText(row.getCell(columnOf(role, PartyField.PHONE))),
                readText(row.getCell(columnOf(role, PartyField.EMAIL))),
                readText(row.getCell(columnOf(role, PartyField.LATITUDE))),
                readText(row.getCell(columnOf(role, PartyField.LONGITUDE))));
    }

    private static boolean isBlank(PartyInput p) {
        return p.name().isEmpty()
                && p.address().isEmpty()
                && p.phone().isEmpty()
                && p.email().isEmpty()
                && p.latitude().isEmpty()
                && p.longitude().isEmpty();
    }

    /**
     * Giá trị ô dạng chuỗi đã trim; ô trống trả chuỗi rỗng.
     *
     * <p>Ô số không dùng {@code DataFormatter} vì nó làm tròn theo định dạng hiển thị (105.7766 ở ô
     * "0.00" thành "105.78"). {@code stripTrailingZeros} để 912345678 không thành "912345678.0" và
     * bị báo nhầm "chỉ bao gồm số".
     */
    private static String readText(XSSFCell cell) {
        if (cell == null) {
            return "";
        }
        CellType type =
                cell.getCellType() == CellType.FORMULA
                        ? cell.getCachedFormulaResultType() // kết quả Excel đã tính sẵn
                        : cell.getCellType();
        return switch (type) {
            case STRING -> Texts.trim(cell.getStringCellValue());
            case NUMERIC ->
                    BigDecimal.valueOf(cell.getNumericCellValue())
                            .stripTrailingZeros()
                            .toPlainString();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case ERROR -> cell.getErrorCellString(); // "#N/A": để validator báo sai định dạng
            default -> "";
        };
    }

    private void keepOnlyDataSheet() {
        for (int i = workbook.getNumberOfSheets() - 1; i > 0; i--) {
            workbook.removeSheetAt(i);
        }
        // Excel không mở được file nếu sheet duy nhất đang bị ẩn.
        workbook.setSheetVisibility(0, SheetVisibility.VISIBLE);
        workbook.setActiveSheet(0);
    }

    private static void clearOldMarks(XSSFRow row, CellPainter painter) {
        for (int col = 1; col < ERROR_COLUMN; col++) {
            XSSFCell cell = row.getCell(col);
            if (cell != null) {
                painter.clearHighlight(cell);
            }
        }
        XSSFCell oldMessage = row.getCell(ERROR_COLUMN);
        if (oldMessage != null) {
            row.removeCell(oldMessage);
        }
    }

    private XSSFCellStyle messageStyle() {
        XSSFFont red = workbook.createFont();
        red.setFontName("Arial");
        red.setFontHeightInPoints((short) 10);
        red.setColor(IndexedColors.RED.getIndex());
        XSSFCellStyle style = workbook.createCellStyle();
        style.setFont(red);
        style.setWrapText(true);
        style.setVerticalAlignment(VerticalAlignment.TOP);
        return style;
    }

    private static void closeQuietly(XSSFWorkbook workbook) {
        if (workbook != null) {
            try {
                workbook.close();
            } catch (IOException ignored) {
                // Workbook mở từ stream, đóng lỗi không ảnh hưởng gì.
            }
        }
    }

    /**
     * Tô / bỏ nền hồng mà vẫn giữ định dạng khác của ô (kiểu Text, viền, font).
     *
     * <p>Trong Excel nhiều ô dùng chung 1 style nên phải clone rồi mới sửa. Bản clone được dùng lại
     * theo style gốc: mỗi workbook chỉ chứa tối đa 64.000 style.
     */
    private static final class CellPainter {

        private final XSSFWorkbook workbook;
        private final Map<Short, XSSFCellStyle> highlighted = new HashMap<>();
        private final Map<Short, XSSFCellStyle> cleared = new HashMap<>();

        CellPainter(XSSFWorkbook workbook) {
            this.workbook = workbook;
        }

        void highlight(XSSFCell cell) {
            XSSFCellStyle base = cell.getCellStyle();
            cell.setCellStyle(
                    highlighted.computeIfAbsent(
                            base.getIndex(),
                            k -> {
                                XSSFCellStyle style = copyOf(base);
                                style.setFillForegroundColor(new XSSFColor(PINK, null));
                                style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                                return style;
                            }));
        }

        void clearHighlight(XSSFCell cell) {
            XSSFCellStyle base = cell.getCellStyle();
            XSSFColor fill = base.getFillForegroundColorColor();
            if (base.getFillPattern() != FillPatternType.SOLID_FOREGROUND
                    || fill == null
                    || !Arrays.equals(PINK, fill.getARGB())) {
                return;
            }
            cell.setCellStyle(
                    cleared.computeIfAbsent(
                            base.getIndex(),
                            k -> {
                                XSSFCellStyle style = copyOf(base);
                                style.setFillPattern(FillPatternType.NO_FILL);
                                return style;
                            }));
        }

        private XSSFCellStyle copyOf(XSSFCellStyle base) {
            XSSFCellStyle style = workbook.createCellStyle();
            style.cloneStyleFrom(base);
            return style;
        }
    }
}
