package krd.kopikar.app;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.ImageView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** Reads the screen only when the user starts it (bubble, quick tile or accessibility button). */
public class CopyService extends AccessibilityService {
    static CopyService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View overlay, bubble;
    private boolean busy;

    @Override protected void onServiceConnected() {
        instance = this;
        wm = getSystemService(WindowManager.class);
        getAccessibilityButtonController().registerAccessibilityButtonCallback(
                new AccessibilityButtonController.AccessibilityButtonCallback() {
                    @Override public void onClicked(AccessibilityButtonController c) { start(); }
                });
        updateBubble();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(Intent i) { shutdown(); return super.onUnbind(i); }
    @Override public void onDestroy() { shutdown(); super.onDestroy(); }

    private void shutdown() {
        instance = null;
        main.removeCallbacksAndMessages(null);
        overlay = remove(overlay);
        bubble = remove(bubble);
    }

    private View remove(View v) {
        if (v != null) try { wm.removeView(v); } catch (IllegalArgumentException ignored) { }
        return null;
    }

    void updateBubble() {
        bubble = remove(bubble);
        if (Store.bubble(this) && overlay == null && !busy) addBubble();
    }

    // ---- reading the screen ----

    void startFromTile() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        else closePanelsLegacy();
        main.postDelayed(this::start, 700);
    }

    @SuppressWarnings("deprecation")
    private void closePanelsLegacy() { sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); }

    void start() {
        if (busy || overlay != null) return;
        List<Item> items = new ArrayList<>();
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null) collect(root, items, 0);
        }
        if (items.isEmpty()) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) collect(root, items, 0);
        }
        if (items.isEmpty() && Build.VERSION.SDK_INT >= 30) ocr();
        else show(items, false);
    }

    private void collect(AccessibilityNodeInfo n, List<Item> out, int depth) {
        if (depth > 60 || out.size() > 600 || !n.isVisibleToUser() || n.isPassword()) return;
        int before = out.size();
        CharSequence t = n.isShowingHintText() ? null : n.getText();
        if (t != null) add(n, t, out);
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo k = n.getChild(i);
            if (k != null) collect(k, out, depth + 1);
        }
        if (out.size() == before && n.getContentDescription() != null) add(n, n.getContentDescription(), out);
    }

    private void add(AccessibilityNodeInfo n, CharSequence t, List<Item> out) {
        String s = t.toString().trim();
        if (s.isEmpty()) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.width() > 2 && r.height() > 2) out.add(new Item(s, r));
    }

    // ---- reading pictures ----

    private void ocr() {
        if (Build.VERSION.SDK_INT < 30) {
            toast("بۆ ئەمە ئەندرۆید 11 یان نوێتر پێویستە. وێنەی شاشە بگرە و لە ناو ئەپەکە بیکەرەوە.");
            return;
        }
        busy = true;
        overlay = remove(overlay);
        bubble = remove(bubble);
        // Give the system time to redraw without our own windows.
        main.postDelayed(this::shoot, 450);
    }

    private void shoot() {
        if (Build.VERSION.SDK_INT < 30) return;
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult r) {
                Bitmap soft = null;
                try (HardwareBuffer hb = r.getHardwareBuffer()) {
                    Bitmap hard = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                    if (hard != null) soft = hard.copy(Bitmap.Config.ARGB_8888, false);
                }
                if (soft == null) { fail("وێنەی شاشە نەگیرا"); return; }
                toast("نووسینەکە دەخوێنرێتەوە…");
                final Bitmap img = soft;
                new Thread(() -> {
                    List<Item> found = null;
                    try { found = Ocr.read(CopyService.this, img); }
                    catch (Exception | UnsatisfiedLinkError e) { android.util.Log.e("Kopikar", "ocr", e); }
                    final List<Item> res = found;
                    main.post(() -> {
                        if (instance == null) return;
                        busy = false;
                        if (res == null) fail("خوێندنەوەی وێنە سەرکەوتوو نەبوو");
                        else show(res, true);
                    });
                }).start();
            }
            @Override public void onFailure(int code) { fail("ئەم ئەپە ڕێگە بە وێنەی شاشە نادات"); }
        });
    }

    private void fail(String msg) { busy = false; toast(msg); updateBubble(); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---- windows ----

    private void show(List<Item> items, boolean fromImage) {
        bubble = remove(bubble);
        CopyOverlay v = new CopyOverlay(this, items, fromImage, new CopyOverlay.Actions() {
            @Override public void close() { overlay = remove(overlay); updateBubble(); }
            @Override public void copy(String s) { Store.copy(CopyService.this, s); close(); }
            @Override public void edit(String s) {
                close();
                startActivity(new Intent(CopyService.this, EditorActivity.class)
                        .putExtra(Intent.EXTRA_TEXT, s).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            @Override public void ocr() { CopyService.this.ocr(); }
        });
        WindowManager.LayoutParams p = params(-1, -1,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        wm.addView(v, p);
        overlay = v;
        v.requestFocus();
    }

    private WindowManager.LayoutParams params(int w, int h, int flags) {
        return new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
    }

    @SuppressLint({"ClickableViewAccessibility", "RtlHardcoded"})
    private void addBubble() {
        ImageView v = new ImageView(this);
        v.setImageResource(R.drawable.ic_tile);
        v.setContentDescription("کۆپیکار");
        v.setBackground(Ui.round(this, Ui.BRAND, 24));
        v.setAlpha(0.85f);
        int pad = Ui.dp(this, 12), size = Ui.dp(this, 48);
        v.setPadding(pad, pad, pad, pad);
        WindowManager.LayoutParams p = params(size, size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = Store.prefs(this).getInt("bx", 0);
        p.y = Store.prefs(this).getInt("by", Ui.dp(this, 260));
        float slop = Ui.dp(this, 8);
        v.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int sx, sy; boolean moved;
            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY(); sx = p.x; sy = p.y; moved = false; break;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.hypot(e.getRawX() - dx, e.getRawY() - dy) > slop) moved = true;
                        if (moved) {
                            p.x = Math.max(0, sx + Math.round(e.getRawX() - dx));
                            p.y = Math.max(0, sy + Math.round(e.getRawY() - dy));
                            wm.updateViewLayout(view, p);
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            int w = getResources().getDisplayMetrics().widthPixels;
                            p.x = p.x + size / 2 < w / 2 ? 0 : w - size;
                            wm.updateViewLayout(view, p);
                            Store.prefs(CopyService.this).edit().putInt("bx", p.x).putInt("by", p.y).apply();
                        } else main.post(CopyService.this::start);
                        break;
                    default: break;
                }
                return true;
            }
        });
        wm.addView(v, p);
        bubble = v;
    }
}
