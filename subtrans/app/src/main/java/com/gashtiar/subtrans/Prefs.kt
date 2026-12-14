package com.gashtiar.subtrans

import android.content.Context
import android.graphics.RectF

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("subtrans", Context.MODE_PRIVATE)

    /** Kurdish text size in sp (14..36). */
    fun textSize(c: Context): Int = sp(c).getInt("size", 20)
    fun setTextSize(c: Context, v: Int) = sp(c).edit().putInt("size", v).apply()

    /**
     * Area of the screen where the video captions are, as fractions of the
     * whole screen, saved separately for portrait and landscape.
     */
    fun region(c: Context, landscape: Boolean): RectF {
        val k = if (landscape) "rl" else "rp"
        val d = if (landscape) RectF(0.04f, 0.50f, 0.96f, 0.97f) else RectF(0f, 0.06f, 1f, 0.42f)
        val p = sp(c)
        return RectF(
            p.getFloat("${k}l", d.left), p.getFloat("${k}t", d.top),
            p.getFloat("${k}r", d.right), p.getFloat("${k}b", d.bottom)
        )
    }

    fun setRegion(c: Context, landscape: Boolean, r: RectF) {
        val k = if (landscape) "rl" else "rp"
        sp(c).edit().putFloat("${k}l", r.left).putFloat("${k}t", r.top)
            .putFloat("${k}r", r.right).putFloat("${k}b", r.bottom).apply()
    }

    /** Only accept caption-style text (light text on a dark box, centred). */
    fun captionsOnly(c: Context): Boolean = sp(c).getBoolean("cc", true)
    fun setCaptionsOnly(c: Context, v: Boolean) = sp(c).edit().putBoolean("cc", v).apply()

    /** Caption (source) language code, or "auto". */
    fun src(c: Context): String = sp(c).getString("src", Lang.AUTO_CODE) ?: Lang.AUTO_CODE
    fun setSrc(c: Context, v: String) = sp(c).edit().putString("src", v).apply()

    /** Translation (target) language code. */
    fun dst(c: Context): String = sp(c).getString("dst", "ckb") ?: "ckb"
    fun setDst(c: Context, v: String) = sp(c).edit().putString("dst", v).apply()

    /** Listen to the video sound when there are no captions (Android 13+). */
    fun listen(c: Context): Boolean = sp(c).getBoolean("listen", true)
    fun setListen(c: Context, v: Boolean) = sp(c).edit().putBoolean("listen", v).apply()

    /** Anthropic API key for natural, fluent translations with Claude (optional). */
    fun apiKey(c: Context): String = sp(c).getString("apikey", "") ?: ""
    fun setApiKey(c: Context, v: String) = sp(c).edit().putString("apikey", v.trim()).apply()

    fun subY(c: Context): Int = sp(c).getInt("suby", -1)
    fun setSubY(c: Context, v: Int) = sp(c).edit().putInt("suby", v).apply()

    fun bubbleX(c: Context): Int = sp(c).getInt("bx", -1)
    fun bubbleY(c: Context): Int = sp(c).getInt("by", -1)
    fun setBubble(c: Context, x: Int, y: Int) = sp(c).edit().putInt("bx", x).putInt("by", y).apply()
}
