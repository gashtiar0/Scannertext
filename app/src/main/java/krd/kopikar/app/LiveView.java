package krd.kopikar.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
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
 * A small live camera square, like the scanner of a shop till. It is shown right where the
 * floating button is, over whatever app is open. Only what is visible in the square is read.
 * Uses the older Camera API on purpose: no extra libraries, and it works on every phone.
 */
@SuppressWarnings("deprecation")
@SuppressLint("ViewConstructor")
final class LiveView extends LinearLayout implements TextureView.SurfaceTextureListener {
    interface Host {
        void close();
        /** The camera gave no picture here. */
        void failed();
        void move(int dx, int dy);
        /** Null when screen scanning is not possible from here. */
        Runnable screen();
    }

    static final int WIDTH = 292, HEIGHT = 200;

    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("camera");
    private final Handler camera;
    private final ExecutorService codes = Executors.newSingleThreadExecutor(), texts = Executors.newSingleThreadExecutor();
    private final FrameLayout box;
    private final TextureView view;
    private final Frame frame;
    private final LinearLayout controls;
    private TextView status;
    private String result;

    // Used on the camera thread.
    private Camera cam;
    private int turn, pw, ph;
    private boolean torch;

    private volatile boolean closed, auto, wantShot, gotFrame, codeBusy, textBusy;
    private volatile String kind;
    private String lastCode, lastNumbers;
    private long codeSeen, codeShown;

    LiveView(Context c, Host host) {
        super(c);
        this.host = host;
        auto = Store.auto(c);
        kind = Store.kind(c);
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        setBackground(Ui.round(c, Ui.CARD, 20));
        int p = Ui.dp(c, 8);
        setPadding(p, p, p, p);

        box = new FrameLayout(c);
        box.setBackgroundColor(0xFF101614);
        box.setClipToOutline(true);
        box.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(c, 14)); }
        });
        view = new TextureView(c);
        view.setSurfaceTextureListener(this);
        box.addView(view, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        frame = new Frame(c);
        box.addView(frame, new FrameLayout.LayoutParams(-1, -1));
        TextView x = Ui.text(c, "✕", 18, 0xFFFFFFFF, true);
        x.setGravity(Gravity.CENTER);
        x.setContentDescription("داخستن");
        x.setBackground(Ui.round(c, 0x99000000, 20));
        x.setOnClickListener(v -> host.close());
        FrameLayout.LayoutParams xp = new FrameLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40), Gravity.TOP | Gravity.LEFT);
        xp.setMargins(Ui.dp(c, 6), Ui.dp(c, 6), 0, 0);
        box.addView(x, xp);
        addView(box, new LayoutParams(-1, Ui.dp(c, HEIGHT)));
        controls = Ui.column(c);
        addView(controls, new LayoutParams(-1, -2));
        dragBy(frame);
        refresh(null);

        thread.start();
        camera = new Handler(thread.getLooper());
        main.postDelayed(() -> { if (!closed && !gotFrame) fail(); }, 3500);
    }

    private void refresh(String note) {
        Context c = getContext();
        controls.removeAllViews();
        if (result != null) {
            String now = result;
            TextView t = Ui.text(c, now, 16, Ui.INK, true);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            Ui.add(controls, t, 6);
        }
        status = Ui.text(c, note != null ? note : auto ? HINTS[index()] : "ڕێکی بخە و «سکان بکە» دابگرە", 13, Ui.MUTED, false);
        Ui.add(controls, status, 4);
        if (result != null) {
            String now = result;
            Ui.add(controls, Ui.row(c, small("کۆپی", true, () -> Store.copy(c, now)),
                    small("دەستکاری", false, () -> {
                        host.close();
                        c.startActivity(new Intent(c, EditorActivity.class).putExtra(Intent.EXTRA_TEXT, now)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    }),
                    small("پاک", false, () -> { result = null; refresh(null); })), 6);
        }
        if (!auto) Ui.add(controls, small("سکان بکە", true, () -> { wantShot = true; status.setText("دەخوێنرێتەوە…"); }), 6);
        LinearLayout kinds = Ui.choices(c, KIND_NAMES, index(), n -> {
            kind = KINDS[n];
            Store.prefs(c).edit().putString("kind", kind).apply();
            result = null;
            refresh(null);
        });
        for (int i = 0; i < kinds.getChildCount(); i++) {
            TextView t = (TextView) kinds.getChildAt(i);
            t.setTextSize(13);
            t.setMaxLines(1);
            t.setMinHeight(Ui.dp(c, 44));
            t.setPadding(0, 0, 0, 0);
        }
        Ui.add(controls, kinds, 6);
        TextView mode = small(auto ? "خۆکار ✓" : "خۆم دەیکەم", false, () -> {
            auto = !auto;
            Store.set(c, "auto", auto);
            refresh(null);
        });
        TextView light = small("لایت", false, () -> camera.post(this::light));
        Runnable screen = host.screen();
        Ui.add(controls, screen == null ? Ui.row(c, mode, light)
                : Ui.row(c, mode, small("شاشە", false, () -> { host.close(); screen.run(); }), light), 6);
    }

    private static final String[] KINDS = {"all", "num", "code", "text"}, KIND_NAMES = {"هەموو", "ژمارە", "بارکۆد", "نووسین"},
            HINTS = {"بیخە ناو چوارگۆشەکە", "تەنها ژمارە دەخوێنێتەوە", "تەنها بارکۆد و QR دەخوێنێتەوە", "تەنها نووسین دەخوێنێتەوە"};

    private int index() { return Math.max(0, java.util.Arrays.asList(KINDS).indexOf(kind)); }

    private TextView small(String s, boolean primary, Runnable r) {
        TextView t = Ui.button(getContext(), s, primary, r);
        t.setTextSize(14);
        t.setMaxLines(1);
        t.setMinHeight(Ui.dp(getContext(), 44));
        t.setPadding(Ui.dp(getContext(), 4), 0, Ui.dp(getContext(), 4), 0);
        return t;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void dragBy(View v) {
        float[] at = new float[2];
        v.setOnTouchListener((w, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE)
                host.move(Math.round(e.getRawX() - at[0]), Math.round(e.getRawY() - at[1]));
            at[0] = e.getRawX();
            at[1] = e.getRawY();
            return true;
        });
    }

    /** Stops everything. The view cannot be used again. */
    void release() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        camera.post(this::closeCamera);
        thread.quitSafely();
        codes.shutdown();
        texts.shutdown();
    }

    private void fail() {
        if (closed) return;
        host.failed();
    }

    // ---- camera thread ----

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { camera.post(() -> open(s)); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { release(); return true; }

    private void open(SurfaceTexture s) {
        if (closed || cam != null) return;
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
            cam.setErrorCallback((code, c) -> main.post(this::fail));
            cam.setDisplayOrientation(info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT ? (360 - turn) % 360 : turn);
            Camera.Parameters p = cam.getParameters();
            Camera.Size size = null;
            for (Camera.Size q : p.getSupportedPreviewSizes())
                if (q.width <= 1920 && (size == null || q.width * q.height > size.width * size.height)) size = q;
            if (size == null) size = p.getPreviewSize();
            pw = size.width; ph = size.height;
            p.setPreviewSize(pw, ph);
            List<String> focus = p.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            cam.setParameters(p);
            cam.setPreviewTexture(s);
            cam.setPreviewCallbackWithBuffer(this::onFrame);
            for (int i = 0; i < 2; i++) cam.addCallbackBuffer(new byte[pw * ph * 3 / 2]);
            boolean side = turn % 180 != 0;
            int uw = side ? ph : pw, uh = side ? pw : ph;
            main.post(() -> fit(uw, uh));
            cam.startPreview();
        } catch (IOException | RuntimeException e) {
            Log.e("Kopikar", "camera", e);
            closeCamera();
            main.post(this::fail);
        }
    }

    /** Fill the square without stretching the picture. */
    private void fit(int uw, int uh) {
        float k = Math.max(box.getWidth() / (float) uw, box.getHeight() / (float) uh);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(uw * k), Math.round(uh * k), Gravity.CENTER);
        // Let the picture be larger than its square; the outline cuts it.
        lp.leftMargin = lp.rightMargin = (box.getWidth() - lp.width) / 2;
        lp.topMargin = lp.bottomMargin = (box.getHeight() - lp.height) / 2;
        view.setLayoutParams(lp);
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
            if (m == null || !m.contains(Camera.Parameters.FLASH_MODE_TORCH)) return;
            p.setFlashMode(torch ? Camera.Parameters.FLASH_MODE_OFF : Camera.Parameters.FLASH_MODE_TORCH);
            cam.setParameters(p);
            torch = !torch;
        } catch (RuntimeException e) { Log.e("Kopikar", "torch", e); }
    }

    private void onFrame(byte[] data, Camera c) {
        if (data == null || closed) return;
        gotFrame = true;
        boolean shot = wantShot && !textBusy;
        String k0 = kind;
        boolean code = auto && !codeBusy && (k0.equals("all") || k0.equals("code"));
        boolean text = shot || auto && !textBusy && !k0.equals("code");
        if (code || text) {
            boolean side = turn % 180 != 0;
            int uw = side ? ph : pw, uh = side ? pw : ph;
            float k = Math.max(WIDTH / (float) uw, HEIGHT / (float) uh);
            int w = Math.min(uw, Math.round(WIDTH / k)), h = Math.min(uh, Math.round(HEIGHT / k));
            byte[] gray = Codes.crop(Codes.rotate(data, pw, ph, turn), uw, uh, w, h);
            try {
                if (code) { codeBusy = true; codes.execute(() -> scanCode(gray, w, h)); }
                if (text) { textBusy = true; if (shot) wantShot = false; texts.execute(() -> scanText(gray, w, h, shot, k0)); }
            } catch (RejectedExecutionException ignored) { }
        }
        c.addCallbackBuffer(data);
    }

    // ---- reading ----

    private void scanCode(byte[] gray, int w, int h) {
        try {
            Result r = Codes.frame(gray, w, h);
            // The same value twice in a row, so a blurred frame cannot give a wrong number.
            String now = r == null ? null : r.getText();
            boolean sure = now != null && now.equals(lastCode);
            lastCode = now;
            if (sure) main.post(() -> gotCode(now, "code", 1500, "بارکۆد کۆپی کرا"));
        } finally { codeBusy = false; }
    }

    /** A short exact value: it is copied at once. */
    private void gotCode(String code, String from, int hold, String note) {
        if (closed || !auto || !kind.equals("all") && !kind.equals(from)) return;
        long now = SystemClock.elapsedRealtime();
        boolean still = code.equals(result) && now - codeSeen < hold;
        codeSeen = codeShown = now;
        // The same product counts again only after it has left the square.
        if (still) return;
        result = code;
        Store.copy(getContext(), code);
        success(note);
    }

    private void scanText(byte[] gray, int w, int h, boolean shot, String k) {
        try {
            int[] px = new int[w * h];
            for (int i = 0; i < px.length; i++) { int v = gray[i] & 255; px[i] = 0xFF000000 | v << 16 | v << 8 | v; }
            Bitmap b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            StringBuilder s = new StringBuilder();
            if (k.equals("num")) {
                String n = String.join("\n", Ocr.numbers(getContext().getApplicationContext(), b));
                // Two equal readings in a row: one wrong digit in a price or IMEI matters.
                boolean sure = !n.isEmpty() && n.equals(lastNumbers);
                lastNumbers = n;
                if (shot) main.post(() -> gotText(n, !n.isEmpty(), true, k));
                else if (sure) main.post(() -> gotCode(n, "num", 4000, "ژمارە کۆپی کرا"));
                return;
            }
            if (shot && !k.equals("text")) for (Item i : Codes.find(b)) s.append(s.length() > 0 ? "\n" : "").append(i.text);
            int letters = s.length() * 10;
            if (!k.equals("code")) for (Item i : Ocr.read(getContext().getApplicationContext(), b)) if (shot || i.conf >= 70) {
                s.append(s.length() > 0 ? "\n" : "").append(i.text);
                for (char ch : i.text.toCharArray()) if (Character.isLetterOrDigit(ch)) letters++;
            }
            String out = s.toString();
            boolean enough = letters >= (shot ? 1 : 8);
            main.post(() -> gotText(out, enough, shot, k));
        } catch (IOException | RuntimeException | OutOfMemoryError | UnsatisfiedLinkError e) {
            Log.e("Kopikar", "text", e);
            if (shot) main.post(() -> gotText("", false, true, k));
        } finally { textBusy = false; }
    }

    private void gotText(String text, boolean enough, boolean shot, String k) {
        if (closed || !shot && !auto || !k.equals(kind)) return;
        if (!enough) { if (shot) status.setText("هیچ نەخوێنرایەوە، نزیکتری بکەوە"); return; }
        if (!shot) {
            // Keep what is shown while the camera is still on the same page, and let a code stay readable.
            if (result != null && TextTools.similar(result, text)) return;
            if (k.equals("all") && codeShown > 0 && SystemClock.elapsedRealtime() - codeShown < 6000) return;
        }
        result = text;
        success("خوێنرایەوە");
    }

    private void success(String note) {
        Beep.play(getContext());
        frame.flash();
        refresh(note);
    }

    /** The four corners and the moving red line. */
    private static final class Frame extends View {
        private final Paint corner = new Paint(Paint.ANTI_ALIAS_FLAG), laser = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long flashAt = -10000;

        Frame(Context c) {
            super(c);
            corner.setStyle(Paint.Style.STROKE);
            corner.setStrokeWidth(Ui.dp(c, 4));
            corner.setStrokeCap(Paint.Cap.ROUND);
            corner.setStrokeJoin(Paint.Join.ROUND);
            laser.setColor(0xFFFF3B30);
            laser.setStrokeWidth(Ui.dp(c, 2));
        }

        void flash() { flashAt = SystemClock.uptimeMillis(); invalidate(); }

        @Override protected void onDraw(Canvas g) {
            Context c = getContext();
            long now = SystemClock.uptimeMillis();
            boolean ok = now - flashAt < 450;
            if (ok) g.drawColor(0x5534C759);
            corner.setColor(ok ? 0xFF34C759 : 0xFFFFFFFF);
            float m = Ui.dp(c, 16), len = Ui.dp(c, 30), w = getWidth(), h = getHeight();
            for (int i = 0; i < 4; i++) {
                float x = i % 2 == 0 ? m : w - m, y = i < 2 ? m : h - m, dx = i % 2 == 0 ? len : -len, dy = i < 2 ? len : -len;
                g.drawLine(x, y, x + dx, y, corner);
                g.drawLine(x, y, x, y + dy, corner);
            }
            float k = (float) (Math.sin(now / 450.0) * 0.5 + 0.5), y = m * 1.6f + (h - m * 3.2f) * k;
            g.drawLine(m * 1.6f, y, w - m * 1.6f, y, laser);
            postInvalidateOnAnimation();
        }
    }
}
