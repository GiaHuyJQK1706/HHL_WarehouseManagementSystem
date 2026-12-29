package com.hhl.wms.file;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

/**
 * Sinh ảnh PNG mã vạch bằng ZXing ({@code BitMatrix} là lưới ô đen/trắng, {@code
 * MatrixToImageWriter} vẽ lưới thành ảnh).
 *
 * <p>"Module" là vạch/ô nhỏ nhất của mã. Mỗi module được vẽ bằng nhiều pixel để khi in, Excel phóng
 * ảnh lên mà cạnh vạch không bị nhòe.
 */
final class BarcodeImages {

    private static final int CODE128_PIXELS_PER_MODULE = 6;

    /** Chuẩn Code128 cần 10 module trắng ở mỗi bên. ZXing tính MARGIN là tổng 2 bên. */
    private static final int CODE128_QUIET_ZONE = 20;

    private static final int QR_SIZE_PX = 600;

    private BarcodeImages() {}

    /** Code128 với tỉ lệ rộng : cao cho trước. */
    static byte[] code128(String content, double aspectRatio) {
        Map<EncodeHintType, ?> hints = Map.of(EncodeHintType.MARGIN, CODE128_QUIET_ZONE);
        Code128Writer writer = new Code128Writer();
        // Lần 1 xin rộng 0 để biết mã dài bao nhiêu module. Lần 2 xin đúng bội số nguyên, nên mọi
        // vạch được phóng đều nhau và ảnh không thừa lề.
        int modules = writer.encode(content, BarcodeFormat.CODE_128, 0, 1, hints).getWidth();
        int width = modules * CODE128_PIXELS_PER_MODULE;
        int height = (int) Math.round(width / aspectRatio);
        return png(writer.encode(content, BarcodeFormat.CODE_128, width, height, hints));
    }

    /** QR mức sửa lỗi M (đọc được khi hỏng khoảng 15%), lề trắng 4 module theo mặc định ZXing. */
    static byte[] qr(String content) {
        try {
            return png(
                    new QRCodeWriter()
                            .encode(
                                    content,
                                    BarcodeFormat.QR_CODE,
                                    QR_SIZE_PX,
                                    QR_SIZE_PX,
                                    Map.of(
                                            EncodeHintType.ERROR_CORRECTION,
                                            ErrorCorrectionLevel.M)));
        } catch (WriterException ex) {
            throw new IllegalStateException("Cannot encode QR content: " + content, ex);
        }
    }

    private static byte[] png(BitMatrix matrix) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot write barcode image", ex);
        }
        return out.toByteArray();
    }
}
