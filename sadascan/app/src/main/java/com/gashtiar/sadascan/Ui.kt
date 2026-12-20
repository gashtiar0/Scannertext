package com.gashtiar.sadascan

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

object Ui {
    const val GREEN = 0xFF22C55E.toInt()
    const val BG = 0xFF0B0F14.toInt()
    const val CARD = 0xFF161B22.toInt()
    const val TEXT = 0xFFF2F5F8.toInt()
    const val MUTED = 0xFF9AA4B2.toInt()
    const val RED = 0xFFEF4444.toInt()

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun round(color: Int, radiusDp: Int, c: Context, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(c, radiusDp).toFloat()
        if (stroke != 0) setStroke(dp(c, 2), stroke)
    }

    fun circle(color: Int, c: Context, stroke: Int = 0) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (stroke != 0) setStroke(dp(c, 3), stroke)
    }

    /** A big rounded button made from a TextView (simple and looks the same on every phone). */
    fun button(c: Context, label: String, color: Int, textColor: Int = 0xFF06210F.toInt()) = TextView(c).apply {
        text = label
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textColor)
        gravity = Gravity.CENTER
        background = round(color, 18, c)
        minHeight = dp(c, 58)
        val p = dp(c, 14)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
    }
}
