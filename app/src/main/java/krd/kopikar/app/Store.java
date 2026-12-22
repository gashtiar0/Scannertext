package krd.kopikar.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/** Settings and copy history, kept only on this phone. */
final class Store {
    private static final int MAX = 100;
    private Store() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("kopikar", Context.MODE_PRIVATE); }
    static boolean bubble(Context c) { return prefs(c).getBoolean("bubble", true); }
    static boolean keepHistory(Context c) { return prefs(c).getBoolean("keep", true); }
    /** auto, ku, ar or en */
    static String lang(Context c) { return prefs(c).getString("lang", "auto"); }
    /** What the camera reads: all, num, code or text */
    static String kind(Context c) { return prefs(c).getString("kind", "all"); }
    static boolean auto(Context c) { return prefs(c).getBoolean("auto", true); }
    static void set(Context c, String key, boolean v) { prefs(c).edit().putBoolean(key, v).apply(); }

    static List<String> history(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("history", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) { prefs(c).edit().remove("history").apply(); }
        return out;
    }

    static void save(Context c, List<String> h) {
        prefs(c).edit().putString("history", new JSONArray(h).toString()).apply();
    }

    static void copy(Context c, String text) {
        if (text.trim().isEmpty()) return;
        c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("kopikar", text));
        if (keepHistory(c)) {
            List<String> h = history(c);
            h.remove(text);
            h.add(0, text);
            while (h.size() > MAX) h.remove(h.size() - 1);
            save(c, h);
        }
        Toast.makeText(c, "کۆپی کرا ✓", Toast.LENGTH_SHORT).show();
    }
}
