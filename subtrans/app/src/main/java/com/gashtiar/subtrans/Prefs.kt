package com.gashtiar.subtrans

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("subtrans", Context.MODE_PRIVATE)

    /** Kurdish text size in sp (14..36). */
    fun textSize(c: Context): Int = sp(c).getInt("size", 20)
    fun setTextSize(c: Context, v: Int) = sp(c).edit().putInt("size", v).apply()

    /** Bottom part of the screen that is read, in percent (20..100). */
    fun region(c: Context): Int = sp(c).getInt("region", 35)
    fun setRegion(c: Context, v: Int) = sp(c).edit().putInt("region", v).apply()

    /** Caption (source) language code, or "auto". */
    fun src(c: Context): String = sp(c).getString("src", Lang.AUTO_CODE) ?: Lang.AUTO_CODE
    fun setSrc(c: Context, v: String) = sp(c).edit().putString("src", v).apply()

    /** Translation (target) language code. */
    fun dst(c: Context): String = sp(c).getString("dst", "ckb") ?: "ckb"
    fun setDst(c: Context, v: String) = sp(c).edit().putString("dst", v).apply()

    fun subY(c: Context): Int = sp(c).getInt("suby", -1)
    fun setSubY(c: Context, v: Int) = sp(c).edit().putInt("suby", v).apply()

    fun bubbleX(c: Context): Int = sp(c).getInt("bx", -1)
    fun bubbleY(c: Context): Int = sp(c).getInt("by", -1)
    fun setBubble(c: Context, x: Int, y: Int) = sp(c).edit().putInt("bx", x).putInt("by", y).apply()
}
