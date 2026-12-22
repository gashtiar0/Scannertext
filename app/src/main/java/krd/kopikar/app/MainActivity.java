package krd.kopikar.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

public class MainActivity extends Activity {
    private static final int PICK = 1;
    private LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        col = Ui.column(this);
        int p = Ui.dp(this, 16);
        col.setPadding(p, p, p, Ui.dp(this, 32));
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); draw(); }

    private LinearLayout card() {
        LinearLayout c = Ui.column(this);
        int p = Ui.dp(this, 16);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.round(this, Ui.CARD, 18));
        Ui.add(col, c, 14);
        return c;
    }

    private void draw() {
        col.removeAllViews();
        col.addView(Ui.text(this, "کۆپیکار", 30, Ui.INK, true));
        boolean on = CopyService.instance != null;

        LinearLayout c = card();
        if (on) {
            c.addView(Ui.text(this, "ئامادەیە", 19, Ui.BRAND, true));
            Ui.add(c, Ui.text(this, "بڕۆ هەر ئەپێک، دەست لە دوگمە سەوزەکە بدە، یەکسەر دەبێتە سکانەری کامێرا. بۆ کۆپیکردنی نووسینی سەر شاشە، نیو چرکە ڕایبگرە.", 16, Ui.INK, false), 6);
        } else {
            c.addView(Ui.text(this, "هێشتا چالاک نییە", 19, Ui.INK, true));
            Ui.add(c, Ui.text(this, "لە پەڕەی داهاتوو «کۆپیکار» بدۆزەرەوە و بیکەرەوە. زۆرجار لە بەشی Downloaded apps ـە.", 16, Ui.INK, false), 6);
            Ui.add(c, Ui.button(this, "چالاککردن", true, () -> go(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))), 12);
            if (Build.VERSION.SDK_INT >= 33) {
                Ui.add(c, Ui.text(this, "ئەگەر نووسی Restricted setting: پەڕەی ئەپەکە بکەرەوە، سێ خاڵەکەی سەرەوە دابگرە، پاشان Allow restricted settings.", 14, Ui.MUTED, false), 14);
                Ui.add(c, Ui.button(this, "پەڕەی ئەپەکە", false, () -> go(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)))), 8);
            }
        }

        c = card();
        c.addView(Ui.text(this, "سکان", 19, Ui.INK, true));
        Ui.add(c, Ui.text(this, "نووسین، QR و بارکۆد، بەبێ ئینتەرنێت.", 15, Ui.MUTED, false), 4);
        Ui.add(c, Ui.modes(this, this::draw), 12);
        Ui.add(c, Ui.languages(this, this::draw), 8);
        Ui.add(c, Ui.row(this, Ui.button(this, "سکانی کامێرا", on, () -> {
                    if (CopyService.instance != null) CopyService.instance.live();
                    else startActivity(new Intent(this, CameraActivity.class));
                }),
                Ui.button(this, "لە گالەری", false, this::pick)), 12);

        c = card();
        toggle(c, "دوگمەی سەر شاشە", "bubble", Store.bubble(this));
        toggle(c, "دەنگی توت توت", "beep", Store.prefs(this).getBoolean("beep", true));
        toggle(c, "هەڵگرتنی مێژووی کۆپی", "keep", Store.keepHistory(this));

        List<String> h = Store.history(this);
        Ui.add(col, Ui.text(this, "مێژوو", 19, Ui.INK, true), 24);
        if (h.isEmpty()) Ui.add(col, Ui.text(this, "ئەوەی کۆپی بکەیت لێرە دەمێنێتەوە.", 15, Ui.MUTED, false), 6);
        for (String s : h) {
            LinearLayout one = card();
            TextView t = Ui.text(this, s, 16, Ui.INK, false);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            one.addView(t, new LinearLayout.LayoutParams(-1, -2));
            Ui.add(one, Ui.row(this,
                    Ui.button(this, "کۆپی", false, () -> Store.copy(this, s)),
                    Ui.button(this, "دەستکاری", false, () -> startActivity(new Intent(this, EditorActivity.class).putExtra(Intent.EXTRA_TEXT, s))),
                    Ui.button(this, "سڕینەوە", false, () -> { List<String> n = Store.history(this); n.remove(s); Store.save(this, n); draw(); })), 10);
        }
        if (!h.isEmpty()) Ui.add(col, Ui.button(this, "سڕینەوەی هەموو مێژوو", false, () -> new AlertDialog.Builder(this)
                .setMessage("هەموو مێژووەکە بسڕدرێتەوە؟ ناگەڕێتەوە.")
                .setPositiveButton("بیسڕەوە", (d, w) -> { Store.save(this, List.of()); draw(); })
                .setNegativeButton("نەخێر", null).show()), 16);
    }

    private void toggle(LinearLayout c, String label, String key, boolean v) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextSize(16);
        s.setTextColor(Ui.INK);
        s.setMinHeight(Ui.dp(this, 48));
        s.setChecked(v);
        s.setOnCheckedChangeListener((x, on) -> {
            Store.set(this, key, on);
            if (key.equals("bubble") && CopyService.instance != null) CopyService.instance.updateBubble();
        });
        c.addView(s, new LinearLayout.LayoutParams(-1, -2));
    }

    @SuppressWarnings("deprecation")
    private void pick() {
        try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICK); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "گالەری نەدۆزرایەوە", Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req == PICK && res == RESULT_OK && d != null && d.getData() != null)
            startActivity(new Intent(this, EditorActivity.class).setData(d.getData()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private void go(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }
}
