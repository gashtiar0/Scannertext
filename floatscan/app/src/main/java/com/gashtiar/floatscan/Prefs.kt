package com.gashtiar.floatscan

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("floatscan", Context.MODE_PRIVATE)

    fun lang(c: Context): String = sp(c).getString("lang", "ckb") ?: "ckb"
    fun setLang(c: Context, v: String) = sp(c).edit().putString("lang", v).apply()

    fun bubbleX(c: Context): Int = sp(c).getInt("bx", -1)
    fun bubbleY(c: Context): Int = sp(c).getInt("by", -1)
    fun setBubble(c: Context, x: Int, y: Int) = sp(c).edit().putInt("bx", x).putInt("by", y).apply()
}
