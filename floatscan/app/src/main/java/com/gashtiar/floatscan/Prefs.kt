package com.gashtiar.floatscan

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("floatscan", Context.MODE_PRIVATE)

    fun lang(c: Context): String = sp(c).getString("lang", "ckb") ?: "ckb"
    fun setLang(c: Context, v: String) = sp(c).edit().putString("lang", v).apply()

    /** "both", "barcode" or "text" */
    fun mode(c: Context): String = sp(c).getString("mode", "both") ?: "both"
    fun setMode(c: Context, v: String) = sp(c).edit().putString("mode", v).apply()

    fun sound(c: Context): Boolean = sp(c).getBoolean("sound", true)
    fun setSound(c: Context, v: Boolean) = sp(c).edit().putBoolean("sound", v).apply()

    fun bubbleX(c: Context): Int = sp(c).getInt("bx", -1)
    fun bubbleY(c: Context): Int = sp(c).getInt("by", -1)
    fun setBubble(c: Context, x: Int, y: Int) = sp(c).edit().putInt("bx", x).putInt("by", y).apply()
}
