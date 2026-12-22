package krd.kopikar.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** See-through holder for the live square: asks for the camera, and is used when the service cannot show it. */
public class CameraActivity extends Activity {
    private FrameLayout root;
    private LiveView live;
    private boolean asked;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        asked = b != null;
        root = new FrameLayout(this);
        root.setOnClickListener(v -> finish());
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (live != null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start();
        else if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.CAMERA}, 1); }
        else message("بۆ سکان مۆڵەتی کامێرا پێویستە.", true);
    }

    private void start() {
        root.removeAllViews();
        live = new LiveView(this, new LiveView.Host() {
            @Override public void close() { finish(); }
            @Override public void failed() { stop(); message("کامێرا نەکرایەوە. ئەپەکانی تری کامێرا دابخە و دووبارە هەوڵ بدەوە.", false); }
            @Override public void move(int dx, int dy) {
                if (live == null) return;
                live.setTranslationX(live.getTranslationX() + dx);
                live.setTranslationY(live.getTranslationY() + dy);
            }
            @Override public Runnable screen() { return null; }
        });
        live.setClickable(true);
        root.addView(live, new FrameLayout.LayoutParams(Ui.dp(this, LiveView.WIDTH + 16), -2, Gravity.CENTER));
    }

    private void stop() {
        if (live == null) return;
        live.release();
        root.removeView(live);
        live = null;
    }

    private void message(String s, boolean settings) {
        root.removeAllViews();
        LinearLayout p = Ui.column(this);
        int m = Ui.dp(this, 16);
        p.setPadding(m, m, m, m);
        p.setBackground(Ui.round(this, Ui.CARD, 20));
        p.setClickable(true);
        p.addView(Ui.text(this, s, 16, Ui.INK, true));
        if (settings) Ui.add(p, Ui.button(this, "ڕێکخستنەکان", true, () -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)))), 12);
        Ui.add(p, Ui.button(this, "داخستن", false, this::finish), 8);
        root.addView(p, new FrameLayout.LayoutParams(Ui.dp(this, 300), -2, Gravity.CENTER));
    }

    @Override protected void onPause() { super.onPause(); stop(); }
    @Override public void finish() { super.finish(); overridePendingTransition(0, 0); }
}
