package krd.kopikar.app;

import android.graphics.Bitmap;
import android.graphics.Rect;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.ResultPoint;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** QR and barcode reading, fully on the phone. */
final class Codes {
    private Codes() {}

    private static Map<DecodeHintType, Object> hints() {
        Map<DecodeHintType, Object> h = new EnumMap<>(DecodeHintType.class);
        h.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        // ITF and Codabar are left out: they are rare and often "found" in ordinary text.
        h.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX,
                BarcodeFormat.AZTEC, BarcodeFormat.PDF_417, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A,
                BarcodeFormat.UPC_E, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93));
        h.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        return h;
    }

    /** One code from an upright grayscale camera frame, or null. Also tries it turned by 90 degrees. */
    static Result frame(byte[] gray, int w, int h) {
        Result r = one(new PlanarYUVLuminanceSource(gray, w, h, 0, 0, w, h, false));
        return r != null ? r : one(new PlanarYUVLuminanceSource(rotate(gray, w, h, 90), h, w, 0, 0, h, w, false));
    }

    private static Result one(LuminanceSource s) {
        try { return new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(s)), hints()); }
        catch (ReaderException | RuntimeException e) { return null; }
    }

    static List<Item> find(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        List<Item> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Result r : all(px, w, h)) {
            if (!seen.add(r.getText())) continue;
            Rect box = null;
            if (r.getResultPoints() != null) for (ResultPoint p : r.getResultPoints()) {
                if (p == null) continue;
                int x = Math.round(p.getX()), y = Math.round(p.getY());
                if (box == null) box = new Rect(x, y, x, y); else box.union(x, y);
            }
            if (box == null) box = new Rect(0, 0, w, h);
            int grow = Math.max(24, Math.max(box.width(), box.height()) / 8);
            box.inset(-grow, -grow);
            out.add(new Item(r.getText(), box));
        }
        return out;
    }

    static Result[] all(int[] px, int w, int h) {
        try {
            return new GenericMultipleBarcodeReader(new MultiFormatReader())
                    .decodeMultiple(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px))), hints());
        } catch (ReaderException | RuntimeException e) { return new Result[0]; }
    }

    /** The middle w by h part of a grayscale image. */
    static byte[] crop(byte[] in, int iw, int ih, int w, int h) {
        byte[] out = new byte[w * h];
        int x = (iw - w) / 2, y = (ih - h) / 2;
        for (int r = 0; r < h; r++) System.arraycopy(in, (y + r) * iw + x, out, r * w, w);
        return out;
    }

    /** Turns a grayscale image clockwise by 0, 90, 180 or 270 degrees. */
    static byte[] rotate(byte[] in, int w, int h, int deg) {
        byte[] out = new byte[w * h];
        for (int y = 0, i = 0; y < h; y++) for (int x = 0; x < w; x++, i++) {
            int o;
            if (deg == 90) o = x * h + (h - 1 - y);
            else if (deg == 180) o = w * h - 1 - i;
            else if (deg == 270) o = (w - 1 - x) * h + y;
            else o = i;
            out[o] = in[i];
        }
        return out;
    }
}
