package krd.kopikar.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Full-screen layer: a box around every piece of text, plus the action panel. */
@SuppressLint("ViewConstructor")
final class CopyOverlay extends FrameLayout {
    interface Actions { void close(); void copy(String s); void edit(String s); void ocr(); }

    private final List<Item> items;
    private final TextView preview;
    private final LinearLayout panel;

    CopyOverlay(Context c, List<Item> items, boolean fromImage, Actions a) {
        super(c);
        this.items = items;
        addView(new Boxes(c), new LayoutParams(-1, -1));

        panel = Ui.column(c);
        panel.setBackground(Ui.round(c, Ui.CARD, 20));
        panel.setElevation(Ui.dp(c, 12));
        int p = Ui.dp(c, 12);
        panel.setPadding(p, p, p, p);
        panel.setClickable(true);
        preview = Ui.text(c, "", 15, Ui.INK, false);
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        panel.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(panel, Ui.row(c,
                Ui.button(c, "کۆپی", true, () -> { if (check()) a.copy(selected()); }),
                Ui.button(c, "دەستکاری", false, () -> { if (check()) a.edit(selected()); }),
                Ui.button(c, "هەموو", false, this::toggleAll)), 10);
        TextView move = Ui.button(c, "گواستنەوە", false, this::movePanel);
        TextView close = Ui.button(c, "داخستن", false, a::close);
        Ui.add(panel, fromImage ? Ui.row(c, move, close)
                : Ui.row(c, Ui.button(c, "خوێندنەوەی وێنە", false, a::ocr), move, close), 8);
        LayoutParams lp = new LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(p, Ui.dp(c, 40), p, Ui.dp(c, 56));
        addView(panel, lp);
        setFocusableInTouchMode(true);
        this.onBack = a::close;
        refresh();
    }

    private final Runnable onBack;

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBack.run();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void movePanel() {
        LayoutParams lp = (LayoutParams) panel.getLayoutParams();
        lp.gravity = lp.gravity == Gravity.BOTTOM ? Gravity.TOP : Gravity.BOTTOM;
        panel.setLayoutParams(lp);
    }

    private boolean check() {
        if (!selected().isEmpty()) return true;
        preview.setText("سەرەتا دەست لە نووسینێک بدە");
        return false;
    }

    private void toggleAll() {
        boolean all = true;
        for (Item i : items) all &= i.on;
        for (Item i : items) i.on = !all;
        refresh();
    }

    private String selected() {
        StringBuilder b = new StringBuilder();
        for (Item i : items) if (i.on) { if (b.length() > 0) b.append('\n'); b.append(i.text); }
        return b.toString();
    }

    private void refresh() {
        String s = selected();
        if (items.isEmpty()) preview.setText("هیچ نووسینێک نەدۆزرایەوە");
        else preview.setText(s.isEmpty() ? "دەست لە نووسینەکان بدە، یان پەنجەت بەسەریاندا بخشێنە" : s.replace('\n', ' '));
        invalidate();
        getChildAt(0).invalidate();
    }

    private final class Boxes extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] at = new int[2];
        private final Set<Item> touched = new HashSet<>();
        private final float r;
        private boolean turnOn;

        Boxes(Context c) {
            super(c);
            r = Ui.dp(c, 5);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Ui.dp(c, 1.5f));
        }

        @Override protected void onDraw(Canvas g) {
            getLocationOnScreen(at);
            g.drawColor(0x40000000);
            for (Item i : items) {
                float l = i.box.left - at[0], t = i.box.top - at[1], rr = i.box.right - at[0], b = i.box.bottom - at[1];
                fill.setColor(i.on ? 0x80FFC857 : 0x260E7C66);
                edge.setColor(i.on ? Ui.MARK : 0xFF3FD0B0);
                g.drawRoundRect(l, t, rr, b, r, r, fill);
                g.drawRoundRect(l, t, rr, b, r, r, edge);
            }
        }

        private Item hit(float x, float y) {
            Item best = null;
            long area = Long.MAX_VALUE;
            int s = Ui.dp(getContext(), 6);
            for (Item i : items) {
                if (x < i.box.left - s || x > i.box.right + s || y < i.box.top - s || y > i.box.bottom + s) continue;
                long a = (long) i.box.width() * i.box.height();
                if (a < area) { area = a; best = i; }
            }
            return best;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) touched.clear();
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                Item i = hit(e.getRawX(), e.getRawY());
                if (i != null) {
                    if (touched.isEmpty()) turnOn = !i.on;
                    if (touched.add(i)) { i.on = turnOn; refresh(); }
                }
            }
            return true;
        }
    }
}
