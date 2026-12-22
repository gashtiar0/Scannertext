package krd.kopikar.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.zxing.Result;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Camera scanner. Automatic mode watches the live picture for codes and clear text;
 * photo mode reads only the picture the user takes.
 * Uses the older Camera API on purpose: no extra libraries, and it works on every phone.
 */
@SuppressWarnings("deprecation")
public class CameraActivity extends Activity implements SurfaceHolder.Callback {
    private FrameLayout root;
    private SurfaceView view;
    private LinearLayout panel;
    private TextView status;
    private Camera cam;
    private int turn, pw, ph;
    private boolean auto, torch, surfaceReady, asked;
    private volatile boolean codeBusy, textBusy, done;
    private String lastCode;
    private ExecutorService codes, texts;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        auto = b != null ? b.getBoolean("auto") : getIntent().getBooleanExtra("auto", true);
        asked = b != null;
        codes = Executors.newSingleThreadExecutor();
        texts = Executors.newSingleThreadExecutor();
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new SurfaceView(this);
        view.getHolder().addCallback(this);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        panel = Ui.column(this);
        int p = Ui.dp(this, 14);
        panel.setPadding(p, p, p, p);
        panel.setBackground(Ui.round(this, Ui.CARD, 20));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(p, p, p, Ui.dp(this, 36));
        root.addView(panel, lp);
        setContentView(root);
        draw();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putBoolean("auto", auto); }

    private void draw() {
        panel.removeAllViews();
        status = Ui.text(this, auto ? "کامێراکە بگرە سەر نووسین یان بارکۆد، خۆی دەیخوێنێتەوە" : "کامێراکە ڕێک بگرە و «وێنە بگرە» دابگرە", 15, Ui.INK, false);
        panel.addView(status);
        Ui.add(panel, Ui.choices(this, new String[]{"خۆکار", "بە وێنە"}, auto ? 0 : 1, n -> { auto = n == 0; draw(); }), 10);
        Ui.add(panel, Ui.languages(this, this::draw), 8);
        TextView light = Ui.button(this, torch ? "لایت بکوژێنەوە" : "لایت", false, this::light);
        TextView close = Ui.button(this, "داخستن", false, this::finish);
        Ui.add(panel, auto ? Ui.row(this, light, close)
                : Ui.row(this, Ui.button(this, "وێنە بگرە", true, this::shoot), light, close), 8);
    }

    // ---- camera ----

    @Override protected void onResume() {
        super.onResume();
        done = false;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { open(); return; }
        if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.CAMERA}, 1); }
        else noPermission();
    }

    private void noPermission() {
        panel.removeAllViews();
        panel.addView(Ui.text(this, "بۆ سکان مۆڵەتی کامێرا پێویستە.", 16, Ui.INK, true));
        Ui.add(panel, Ui.row(this, Ui.button(this, "ڕێکخستنەکان", true, () -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)))),
                Ui.button(this, "داخستن", false, this::finish)), 12);
    }

    @Override protected void onPause() { super.onPause(); done = true; closeCamera(); }

    @Override protected void onDestroy() { codes.shutdown(); texts.shutdown(); super.onDestroy(); }

    @Override public void surfaceCreated(SurfaceHolder h) { surfaceReady = true; open(); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; closeCamera(); }

    private void open() {
        if (cam != null || !surfaceReady || done
                || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            int id = 0;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { id = i; break; }
            }
            Camera.getCameraInfo(id, info);
            cam = Camera.open(id);
            turn = info.orientation;
            cam.setDisplayOrientation(info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT ? (360 - turn) % 360 : turn);
            Camera.Parameters p = cam.getParameters();
            Camera.Size s = best(p.getSupportedPreviewSizes(), 1920);
            pw = s.width; ph = s.height;
            p.setPreviewSize(pw, ph);
            Camera.Size pic = best(p.getSupportedPictureSizes(), 4200);
            p.setPictureSize(pic.width, pic.height);
            List<String> focus = p.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_AUTO))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            cam.setParameters(p);
            fit();
            cam.setPreviewDisplay(view.getHolder());
            cam.setPreviewCallbackWithBuffer(this::onFrame);
            for (int i = 0; i < 2; i++) cam.addCallbackBuffer(new byte[pw * ph * 3 / 2]);
            cam.startPreview();
            torch = false;
            draw();
        } catch (IOException | RuntimeException e) {
            Log.e("Kopikar", "camera", e);
            closeCamera();
            status.setText("کامێرا نەکرایەوە. ئەپەکانی تر دابخە و دووبارە هەوڵ بدەوە.");
        }
    }

    private static Camera.Size best(List<Camera.Size> all, int maxWidth) {
        Camera.Size out = null;
        for (Camera.Size s : all) if (s.width <= maxWidth && (out == null || s.width * s.height > out.width * out.height)) out = s;
        return out != null ? out : all.get(0);
    }

    /** Fill the screen without stretching the picture. */
    private void fit() {
        int W = root.getWidth(), H = root.getHeight();
        if (W == 0 || H == 0) return;
        boolean side = turn % 180 != 0;
        float iw = side ? ph : pw, ih = side ? pw : ph, k = Math.max(W / iw, H / ih);
        view.setLayoutParams(new FrameLayout.LayoutParams(Math.round(iw * k), Math.round(ih * k), Gravity.CENTER));
    }

    private void closeCamera() {
        if (cam == null) return;
        try { cam.setPreviewCallbackWithBuffer(null); cam.stopPreview(); } catch (RuntimeException ignored) { }
        cam.release();
        cam = null;
    }

    private void light() {
        if (cam == null) return;
        try {
            Camera.Parameters p = cam.getParameters();
            List<String> m = p.getSupportedFlashModes();
            if (m == null || !m.contains(Camera.Parameters.FLASH_MODE_TORCH)) { status.setText("ئەم مۆبایلە لایتی نییە"); return; }
            p.setFlashMode(torch ? Camera.Parameters.FLASH_MODE_OFF : Camera.Parameters.FLASH_MODE_TORCH);
            cam.setParameters(p);
            torch = !torch;
            draw();
        } catch (RuntimeException e) { Log.e("Kopikar", "torch", e); }
    }

    // ---- automatic ----

    private void onFrame(byte[] data, Camera c) {
        if (data == null) return;
        if (auto && !done && data.length >= pw * ph && (!codeBusy || !textBusy)) {
            byte[] gray = new byte[pw * ph];
            System.arraycopy(data, 0, gray, 0, gray.length);
            int w = pw, h = ph, deg = turn;
            try {
                if (!codeBusy) { codeBusy = true; codes.execute(() -> scanCode(gray, w, h, deg)); }
                if (!textBusy) { textBusy = true; texts.execute(() -> scanText(gray, w, h, deg)); }
            } catch (RejectedExecutionException ignored) { }
        }
        c.addCallbackBuffer(data);
    }

    private void scanCode(byte[] gray, int w, int h, int deg) {
        try {
            boolean side = deg % 180 != 0;
            Result r = Codes.frame(Codes.rotate(gray, w, h, deg), side ? h : w, side ? w : h);
            // The same value twice in a row, so a blurred frame cannot give a wrong number.
            String now = r == null ? null : r.getText();
            boolean sure = now != null && now.equals(lastCode);
            lastCode = now;
            if (sure) finishWith(r.getText(), "بارکۆد: " + r.getBarcodeFormat().name().replace('_', ' '));
        } finally { codeBusy = false; }
    }

    private void scanText(byte[] gray, int w, int h, int deg) {
        try {
            int[] px = new int[w * h];
            for (int i = 0; i < px.length; i++) { int v = gray[i] & 255; px[i] = 0xFF000000 | v << 16 | v << 8 | v; }
            Bitmap b = turned(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), deg);
            StringBuilder s = new StringBuilder();
            int letters = 0;
            for (Item i : Ocr.read(getApplicationContext(), b)) if (i.conf >= 70) {
                s.append(s.length() > 0 ? "\n" : "").append(i.text);
                for (char ch : i.text.toCharArray()) if (Character.isLetterOrDigit(ch)) letters++;
            }
            if (letters >= 10) finishWith(s.toString(), null);
        } catch (IOException | RuntimeException | OutOfMemoryError | UnsatisfiedLinkError e) { Log.e("Kopikar", "auto", e); }
        finally { textBusy = false; }
    }

    private void finishWith(String text, String note) {
        runOnUiThread(() -> {
            if (done || !auto || isFinishing()) return;
            show(text, note);
        });
    }

    // ---- photo ----

    private void shoot() {
        if (cam == null || done) return;
        done = true;
        status.setText("وێنە دەگیرێت…");
        try {
            cam.takePicture(null, null, (jpeg, c) -> {
                status.setText("دەخوێنرێتەوە…");
                int deg = turn;
                texts.execute(() -> readPhoto(jpeg, deg));
            });
        } catch (RuntimeException e) { Log.e("Kopikar", "shoot", e); again("وێنەکە نەگیرا، دووبارە هەوڵ بدەوە"); }
    }

    private void readPhoto(byte[] jpeg, int deg) {
        String text = null;
        boolean code = false;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = Math.max(o.outWidth, o.outHeight) > 4400 ? 2 : 1;
            Bitmap b = turned(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o), deg);
            float k = 3000f / Math.max(b.getWidth(), b.getHeight());
            if (k < 1) b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
            List<Item> all = Codes.find(b);
            code = !all.isEmpty();
            all.addAll(Ocr.read(getApplicationContext(), b));
            StringBuilder s = new StringBuilder();
            for (Item i : all) s.append(s.length() > 0 ? "\n" : "").append(i.text);
            text = s.toString();
        } catch (IOException | RuntimeException | OutOfMemoryError | UnsatisfiedLinkError e) { Log.e("Kopikar", "photo", e); }
        final String out = text;
        final String note = code ? "بارکۆدیش دۆزرایەوە، لە دێڕی یەکەمدایە." : null;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (out == null) again("نەخوێنرایەوە، دووبارە هەوڵ بدەوە");
            else if (out.isEmpty()) again("هیچ نووسین یان بارکۆدێک نەدۆزرایەوە. نزیکتر ببەوە و دووبارە بیگرە.");
            else show(out, note);
        });
    }

    private void again(String msg) {
        done = false;
        if (cam != null) try { cam.startPreview(); } catch (RuntimeException e) { closeCamera(); open(); }
        status.setText(msg);
    }

    private static Bitmap turned(Bitmap b, int deg) {
        if (deg == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private void show(String text, String note) {
        done = true;
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        startActivity(new Intent(this, EditorActivity.class).putExtra(Intent.EXTRA_TEXT, text).putExtra("note", note));
        finish();
    }
}
