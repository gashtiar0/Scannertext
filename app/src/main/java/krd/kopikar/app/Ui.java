package krd.kopikar.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int BRAND = 0xFF0E7C66, INK = 0xFF14231F, MUTED = 0xFF5B6B66, SOFT = 0xFFDDEBE6, CARD = 0xFFFFFFFF, MARK = 0xFFFFC857;
    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable round(Context c, int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(c, r));
        return g;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    static TextView button(Context c, String s, boolean primary, Runnable r) {
        TextView t = text(c, s, 15, primary ? 0xFFFFFFFF : INK, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 48));
        t.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000), round(c, primary ? BRAND : SOFT, 12), null));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return l;
    }

    /** Equal-width buttons side by side. */
    static LinearLayout row(Context c, View... views) {
        LinearLayout l = new LinearLayout(c);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) p.setMarginStart(dp(c, 8));
            l.addView(views[i], p);
        }
        return l;
    }

    /** A row of choices where exactly one is active. */
    static LinearLayout choices(Context c, String[] labels, int chosen, java.util.function.IntConsumer pick) {
        View[] v = new View[labels.length];
        for (int i = 0; i < v.length; i++) {
            final int n = i;
            v[i] = button(c, labels[i], i == chosen, () -> pick.accept(n));
            v[i].setPadding(dp(c, 4), dp(c, 6), dp(c, 4), dp(c, 6));
        }
        return row(c, v);
    }

    /** Automatic, or the user does it by hand. Shared by the screen and camera scanners. */
    static LinearLayout modes(Context c, Runnable changed) {
        return choices(c, new String[]{"خۆکار", "خۆم دەیکەم"}, Store.auto(c) ? 0 : 1, n -> {
            Store.set(c, "auto", n == 0);
            changed.run();
        });
    }

    static final String[] LANG_NAMES = {"خۆکار", "کوردی", "عەرەبی", "English"}, LANGS = {"auto", "ku", "ar", "en"};

    static LinearLayout languages(Context c, Runnable changed) {
        return choices(c, LANG_NAMES, java.util.Arrays.asList(LANGS).indexOf(Store.lang(c)), n -> {
            Store.prefs(c).edit().putString("lang", LANGS[n]).apply();
            changed.run();
        });
    }

    static void add(LinearLayout l, View v, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(l.getContext(), top);
        l.addView(v, p);
    }
}
