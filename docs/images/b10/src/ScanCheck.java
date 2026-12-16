import com.google.zxing.*;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import javax.imageio.ImageIO;
import java.io.File;
import java.util.*;
/** Quét lại nhãn đã in (PNG 150 dpi render từ PDF) bằng ZXing: đọc Code128 và QR. */
public class ScanCheck { public static void main(String[] a) throws Exception {
  for (String f : a) {
    var img = ImageIO.read(new File(f)); var bmp = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(img)));
    for (var fmt : List.of(BarcodeFormat.CODE_128, BarcodeFormat.QR_CODE)) {
      var r = new MultiFormatReader().decode(bmp, Map.of(DecodeHintType.POSSIBLE_FORMATS, List.of(fmt), DecodeHintType.TRY_HARDER, true));
      System.out.println(f + " " + fmt + " = " + r.getText());
    }
  }
}}
