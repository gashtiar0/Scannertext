package krd.kopikar.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** Edit copied text, or read the text out of a shared picture. */
public class EditorActivity extends Activity {
    private EditText edit;
    private TextView status;
    private LinearLayout found;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = Ui.column(this);
        int p = Ui.dp(this, 16);
        col.setPadding(p, p, p, p);
        col.addView(Ui.text(this, "دەستکاری", 24, Ui.INK, true));
        status = Ui.text(this, "", 15, Ui.MUTED, false);
        status.setVisibility(View.GONE);
        Ui.add(col, status, 6);

        edit = new EditText(this);
        edit.setTextSize(18);
        edit.setTextColor(Ui.INK);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        edit.setBackground(Ui.round(this, Ui.CARD, 16));
        edit.setPadding(p, p, p, p);
        edit.setMinLines(6);
        edit.setHint("نووسینەکە لێرە دەردەکەوێت");
        Ui.add(col, edit, 12);

        Ui.add(col, Ui.row(this,
                Ui.button(this, "کۆپی", true, () -> Store.copy(this, text())),
                Ui.button(this, "ناردن", false, this::share),
                Ui.button(this, "گەڕان", false, () -> { if (!text().trim().isEmpty())
                    open(Uri.parse("https://www.google.com/search?q=" + Uri.encode(text().trim()))); })), 12);
        Ui.add(col, Ui.row(this,
                Ui.button(this, "پیتی کوردی", false, () -> edit.setText(TextTools.fixKurdish(text()))),
                Ui.button(this, "ژمارەی 123", false, () -> edit.setText(TextTools.latinDigits(text()))),
                Ui.button(this, "یەک دێڕ", false, () -> edit.setText(text().replaceAll("\\s*\\n\\s*", " ")))), 8);
        found = Ui.column(this);
        Ui.add(col, found, 16);

        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void afterTextChanged(Editable s) { detect(); }
        });
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(col);
        setContentView(sv);
        if (b != null) edit.setText(b.getString("text", ""));
        else load(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); load(i); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString("text", text()); }

    private String text() { return edit.getText().toString(); }

    @SuppressWarnings("deprecation")
    private void load(Intent i) {
        Uri img = i.getData() != null ? i.getData() : i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (img != null) { readImage(img); return; }
        CharSequence s = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (s != null) edit.setText(s);
        String note = i.getStringExtra("note");
        status.setVisibility(note == null ? View.GONE : View.VISIBLE);
        status.setText(note);
    }

    private void readImage(Uri uri) {
        status.setVisibility(View.VISIBLE);
        status.setText("نووسینی ناو وێنەکە دەخوێنرێتەوە…");
        new Thread(() -> {
            String res = null;
            try {
                Bitmap bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, info, src) -> {
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int max = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    if (max > 3000) {
                        float k = 3000f / max;
                        d.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * k)),
                                Math.max(1, Math.round(info.getSize().getHeight() * k)));
                    }
                });
                if (bmp.getConfig() != Bitmap.Config.ARGB_8888) bmp = bmp.copy(Bitmap.Config.ARGB_8888, false);
                StringBuilder b = new StringBuilder();
                List<Item> all = Codes.find(bmp);
                all.addAll(Ocr.read(getApplicationContext(), bmp));
                for (Item it : all) b.append(b.length() > 0 ? "\n" : "").append(it.text);
                res = b.toString();
            } catch (Exception | OutOfMemoryError | UnsatisfiedLinkError e) { android.util.Log.e("Kopikar", "image", e); }
            final String out = res;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (out == null) status.setText("نەتوانرا وێنەکە بخوێنرێتەوە. وێنەیەکی تر تاقی بکەوە.");
                else if (out.isEmpty()) status.setText("هیچ نووسینێک لەم وێنەیەدا نەدۆزرایەوە.");
                else { status.setText("تەواو بوو. پێش بەکارهێنان چاوێکی پێدا بخشێنە، ڕەنگە هەڵەی تێدا بێت."); edit.setText(out); }
            });
        }).start();
    }

    private void detect() {
        found.removeAllViews();
        List<TextTools.Found> list = TextTools.detect(text());
        for (TextTools.Found f : list.subList(0, Math.min(12, list.size()))) {
            TextView v = Ui.text(this, f.value, 16, Ui.INK, true);
            v.setTextDirection(View.TEXT_DIRECTION_LTR);
            v.setOnClickListener(x -> Store.copy(this, f.value));
            Ui.add(found, v, 12);
            TextView copy = Ui.button(this, "کۆپی", false, () -> Store.copy(this, f.value));
            if (f.type == TextTools.PHONE) Ui.add(found, Ui.row(this, copy,
                    Ui.button(this, "پەیوەندی", false, () -> open(Uri.fromParts("tel", f.value, null))),
                    Ui.button(this, "واتساپ", false, () -> open(Uri.parse("https://wa.me/" + TextTools.whatsapp(f.value))))), 6);
            else if (f.type == TextTools.LINK) Ui.add(found, Ui.row(this, copy, Ui.button(this, "کردنەوە", false,
                    () -> open(Uri.parse(f.value.toLowerCase().startsWith("http") ? f.value : "https://" + f.value)))), 6);
            else Ui.add(found, Ui.row(this, copy, Ui.button(this, "ئیمەیڵ", false,
                    () -> open(Uri.fromParts("mailto", f.value, null)))), 6);
        }
    }

    private void share() {
        if (text().trim().isEmpty()) return;
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text()), "ناردن"));
    }

    private void open(Uri u) {
        String s = u.getScheme();
        String action = "tel".equals(s) ? Intent.ACTION_DIAL : "mailto".equals(s) ? Intent.ACTION_SENDTO : Intent.ACTION_VIEW;
        try { startActivity(new Intent(action, u)); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "هیچ ئەپێک نییە بۆ کردنەوەی", Toast.LENGTH_SHORT).show(); }
    }
}
