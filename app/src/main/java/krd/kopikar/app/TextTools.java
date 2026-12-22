package krd.kopikar.app;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure text helpers, with no Android dependencies so they can be tested on a computer. */
final class TextTools {
    private TextTools() {}

    static final int PHONE = 0, LINK = 1, EMAIL = 2;

    static final class Found {
        final int type; final String value;
        Found(int type, String value) { this.type = type; this.value = value; }
    }

    private static final Pattern EMAIL_P = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern LINK_P = Pattern.compile("(?:https?://|www\\.)[^\\s\\u0600-\\u06FF]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE_P = Pattern.compile("(?<![\\d+])(?:\\+|00)?\\d(?:[ \\-()]?\\d){8,14}(?!\\d)");
    private static final Pattern KURDISH_P = Pattern.compile("[ەڕڵۆێڤ]");

    static String latinDigits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c >= '٠' && c <= '٩') b.append((char) ('0' + c - '٠'));
            else if (c >= '۰' && c <= '۹') b.append((char) ('0' + c - '۰'));
            else b.append(c);
        }
        return b.toString();
    }

    static boolean looksKurdish(String s) { return KURDISH_P.matcher(s).find(); }

    /** Arabic keyboard letters to the standard Sorani ones. */
    static String fixKurdish(String s) {
        return s.replace("\u0647\u200C", "\u06D5")
                .replace('\u0643', '\u06A9').replace('\u064A', '\u06CC').replace('\u0649', '\u06CC')
                .replaceAll("(?<=\\p{L})\u0647(?!\\p{L})", "\u06D5")
                .replaceAll("\u06D5\u200C(?=\\p{L})", "\u06D5");
    }

    static String cleanOcr(String s) {
        return s.replaceAll("[\u200E\u200F\u202A-\u202E\u2066-\u2069]", "").trim();
    }

    /** True when most letters are Latin, so the English model will read the line better. */
    static boolean mostlyLatin(String s) {
        int latin = 0, arabic = 0;
        for (char c : s.toCharArray()) {
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '\u00C0' && c <= '\u024F')) latin++;
            else if (c >= '\u0600' && c <= '\u06FF' && Character.isLetter(c)) arabic++;
        }
        return latin > arabic;
    }

    /** True when two readings are mostly the same words, as with two frames of one page. */
    static boolean similar(String a, String b) {
        java.util.Set<String> x = new java.util.HashSet<>(java.util.Arrays.asList(a.trim().split("\\s+")));
        java.util.Set<String> y = new java.util.HashSet<>(java.util.Arrays.asList(b.trim().split("\\s+")));
        int small = Math.min(x.size(), y.size());
        x.retainAll(y);
        return x.size() * 2 >= small;
    }

    private static final Pattern NUMBER_P = Pattern.compile("(?<![\\p{L}\\d.,/\\-])\\+?\\d(?:[.,\u066B\u066C/\\-]?\\d)*(?![\\p{L}\\d])");
    private static final Pattern SPACED_P = Pattern.compile("(?<![\\p{L}\\d.,/\\-])(?:[+0]\\d*(?: \\d{2,4}){2,5}|\\d{2}(?: \\d{6}){2} \\d)(?![\\p{L}\\d])");

    /** The numbers in a line: prices without thousand marks, spaced phone and IMEI numbers in one piece. */
    static List<String> numbers(String line) {
        String s = latinDigits(line);
        Matcher m = SPACED_P.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String v = m.group().replace(" ", "");
            m.appendReplacement(b, v.length() >= 10 && v.length() <= 16 ? Matcher.quoteReplacement(v) : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(b);
        List<String> out = new ArrayList<>();
        m = NUMBER_P.matcher(b);
        while (m.find()) {
            String v = m.group();
            if (v.matches("\\d{1,3}(?:[.,\u066B\u066C]\\d{3})+")) v = v.replaceAll("\\D", "");
            v = v.replace('\u066B', '.');
            if (v.replaceAll("\\D", "").length() >= 2) out.add(v);
        }
        return out;
    }

    static int latinLetters(String s) {
        int n = 0;
        for (char c : s.toCharArray()) if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) n++;
        return n;
    }

    static boolean hasContent(String s) {
        int n = 0;
        for (char c : s.toCharArray()) if (Character.isLetterOrDigit(c) && ++n >= 2) return true;
        return false;
    }

    static List<Found> detect(String raw) {
        String s = latinDigits(raw);
        List<Found> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        Matcher m = EMAIL_P.matcher(s);
        while (m.find()) if (seen.add(m.group())) out.add(new Found(EMAIL, m.group()));
        m = LINK_P.matcher(s);
        while (m.find()) {
            String v = m.group().replaceAll("[.,;:!?)\\]]+$", "");
            if (seen.add(v)) out.add(new Found(LINK, v));
        }
        m = PHONE_P.matcher(LINK_P.matcher(s).replaceAll(" "));
        while (m.find()) {
            String v = m.group().replaceAll("[ \\-()]", "");
            // Real numbers start with 0 or +; this keeps IMEI and price digits out.
            if ((v.startsWith("0") || v.startsWith("+")) && seen.add(v)) out.add(new Found(PHONE, v));
        }
        return out;
    }

    /** Digits for wa.me: local Iraqi 07xx becomes 9647xx. */
    static String whatsapp(String phone) {
        if (phone.startsWith("+")) return phone.substring(1);
        if (phone.startsWith("00")) return phone.substring(2);
        if (phone.startsWith("0")) return "964" + phone.substring(1);
        return phone;
    }
}
