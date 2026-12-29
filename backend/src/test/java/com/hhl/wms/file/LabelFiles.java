package com.hhl.wms.file;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import javax.imageio.ImageIO;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Đọc lại file nhãn trong test: mở workbook, lấy chữ trong ô, quét mã trên ảnh. */
public final class LabelFiles {

    private LabelFiles() {}

    public static XSSFWorkbook open(byte[] file) throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(file));
    }

    public static List<String> sheetNames(XSSFWorkbook workbook) {
        return StreamSupport.stream(workbook.spliterator(), false)
                .map(s -> s.getSheetName())
                .toList();
    }

    public static String text(XSSFSheet sheet, String cell) {
        var ref = new CellReference(cell);
        return sheet.getRow(ref.getRow()).getCell(ref.getCol()).getStringCellValue();
    }

    /** Hai ảnh của nhãn theo thứ tự vẽ: Code128 rồi QR. */
    public static List<XSSFPicture> pictures(XSSFSheet sheet) {
        return sheet.getDrawingPatriarch().getShapes().stream()
                .map(XSSFPicture.class::cast)
                .toList();
    }

    public static String scanCode128(XSSFSheet sheet) throws Exception {
        return scan(pictures(sheet).get(0), BarcodeFormat.CODE_128);
    }

    public static String scanQr(XSSFSheet sheet) throws Exception {
        return scan(pictures(sheet).get(1), BarcodeFormat.QR_CODE);
    }

    /**
     * Chỉ chấp nhận đúng loại mã {@code format}: đọc nhầm loại thì ném {@link NotFoundException}.
     */
    private static String scan(XSSFPicture picture, BarcodeFormat format) throws Exception {
        BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(picture.getPictureData().getData()));
        BinaryBitmap bitmap =
                new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        return new MultiFormatReader()
                .decode(bitmap, Map.of(DecodeHintType.POSSIBLE_FORMATS, List.of(format)))
                .getText();
    }
}
