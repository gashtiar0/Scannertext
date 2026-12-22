package krd.kopikar.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Offline recognition: the Arabic-script model finds the lines, then the Kurdish and English models re-read theirs. */
final class Ocr {
    private Ocr() {}

    private static void unpack(Context c, String lang) throws IOException {
        File dir = new File(c.getFilesDir(), "tessdata");
        File out = new File(dir, lang + ".traineddata");
        if (out.exists()) return;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("mkdir");
        File tmp = new File(dir, lang + ".tmp");
        try (InputStream in = c.getAssets().open("tessdata/" + lang + ".traineddata");
             OutputStream os = new FileOutputStream(tmp)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) os.write(b, 0, n);
        }
        if (!tmp.renameTo(out)) throw new IOException("rename");
    }

    private static TessBaseAPI open(Context c, String lang) throws IOException {
        unpack(c, lang);
        TessBaseAPI t = new TessBaseAPI();
        if (!t.init(c.getFilesDir().getAbsolutePath(), lang)) { t.recycle(); throw new IOException("init " + lang); }
        return t;
    }

    private static final class Line {
        String text; float conf; final Rect box;
        Line(String t, float c, Rect b) { text = t; conf = c; box = b; }
    }

    /** Blocking; call from a worker thread. The bitmap must be a software ARGB_8888 one. */
    static synchronized List<Item> read(Context c, Bitmap bmp) throws IOException {
        List<Line> lines = new ArrayList<>();
        String lang = Store.lang(c);
        boolean english = lang.equals("en"), kurdish = lang.equals("ku"), auto = lang.equals("auto");
        TessBaseAPI t = open(c, english ? "eng" : "Arabic");
        try {
            t.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            t.setImage(bmp);
            t.getUTF8Text();
            ResultIterator it = t.getResultIterator();
            if (it != null) {
                int level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE;
                it.begin();
                do {
                    String text = it.getUTF8Text(level);
                    Rect r = it.getBoundingRect(level);
                    if (text == null || r == null || !r.intersect(0, 0, bmp.getWidth(), bmp.getHeight())) continue;
                    text = TextTools.cleanOcr(text);
                    kurdish |= auto && TextTools.looksKurdish(text);
                    lines.add(new Line(text, it.confidence(level), r));
                } while (it.next(level));
                it.delete();
            }
        } finally { t.recycle(); }

        if (!english) reread(c, bmp, lines, "eng", true);
        if (kurdish) reread(c, bmp, lines, "ckb", false);

        List<Item> out = new ArrayList<>();
        for (Line l : lines) if (l.conf >= 35 && TextTools.hasContent(l.text)) {
            Item i = new Item(l.text, l.box);
            i.conf = l.conf;
            out.add(i);
        }
        return out;
    }

    /** Only the numbers in the picture. */
    static synchronized List<String> numbers(Context c, Bitmap bmp) throws IOException {
        List<String> out = digits(c, bmp, "eng", "0-9");
        // The Kurdish model is the one that reads Arabic-style digits well.
        return out.isEmpty() ? digits(c, bmp, "ckb", "\\x{660}-\\x{669}\\x{6F0}-\\x{6F9}") : out;
    }

    private static List<String> digits(Context c, Bitmap bmp, String lang, String range) throws IOException {
        List<String> out = new ArrayList<>();
        TessBaseAPI t = open(c, lang);
        try {
            t.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            t.setImage(bmp);
            t.getUTF8Text();
            ResultIterator it = t.getResultIterator();
            if (it == null) return out;
            int level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE;
            it.begin();
            do {
                String s = it.getUTF8Text(level);
                if (s == null || it.confidence(level) < 60 || !s.matches("(?s).*[" + range + "].*")) continue;
                for (String n : TextTools.numbers(TextTools.cleanOcr(s))) if (!out.contains(n)) out.add(n);
            } while (it.next(level));
            it.delete();
        } finally { t.recycle(); }
        return out;
    }

    /** Reads matching lines again with a model made for that language, keeping the better result. */
    private static void reread(Context c, Bitmap bmp, List<Line> lines, String lang, boolean latin) throws IOException {
        TessBaseAPI t = null;
        try {
            for (Line l : lines) {
                if (latin ? !TextTools.mostlyLatin(l.text) : TextTools.latinLetters(l.text) > 2) continue;
                if (t == null) { t = open(c, lang); t.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_LINE); }
                int pad = Math.max(4, l.box.height() / 5);
                int x = Math.max(0, l.box.left - pad), y = Math.max(0, l.box.top - pad);
                t.setImage(Bitmap.createBitmap(bmp, x, y,
                        Math.min(bmp.getWidth(), l.box.right + pad) - x, Math.min(bmp.getHeight(), l.box.bottom + pad) - y));
                String s = t.getUTF8Text();
                if (s == null || s.trim().isEmpty() || t.meanConfidence() < l.conf - (latin ? 0 : 10)) continue;
                l.text = TextTools.cleanOcr(s);
                l.conf = t.meanConfidence();
            }
        } finally { if (t != null) t.recycle(); }
    }
}
