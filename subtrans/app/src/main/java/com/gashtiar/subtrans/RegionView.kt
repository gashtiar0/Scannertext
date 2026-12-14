package com.gashtiar.subtrans

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * Dims everything outside a rounded scan frame. The frame can be resized by
 * dragging its corners or moved by dragging inside it. A plain tap is
 * forwarded via [onTap] (used for tap-to-focus).
 */
class RegionView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var onTap: ((Float, Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val frame = RectF()
    private var initialised = false

    private val dimPaint = Paint().apply { color = Color.argb(120, 0, 0, 0) }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5 * density
        strokeCap = Paint.Cap.ROUND
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.argb(110, 255, 255, 255)
    }

    private var pulseUntil = 0L
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6 * resources.displayMetrics.density
        color = Color.parseColor("#19C37D")
    }

    /** Briefly outlines the frame in green (successful scan). */
    fun pulse() {
        pulseUntil = System.currentTimeMillis() + 350
        invalidate()
        postDelayed({ invalidate() }, 380)
    }

    /** The frame as fractions (0..1) of this view's size. */
    fun frameFraction(): RectF =
        if (width == 0 || height == 0) RectF(0.06f, 0.25f, 0.94f, 0.6f)
        else RectF(frame.left / width, frame.top / height, frame.right / width, frame.bottom / height)

    /** Initial frame, in this view's own pixel coordinates (set before layout). */
    var initialFrame: RectF? = null

    /** Current frame in this view's pixel coordinates. */
    fun frameRect(): RectF = RectF(frame)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialised || oldw == 0) {
            val f = initialFrame
            if (f != null) {
                frame.set(
                    f.left.coerceIn(0f, w - 80f), f.top.coerceIn(0f, h - 80f),
                    f.right.coerceIn(80f, w.toFloat()), f.bottom.coerceIn(80f, h.toFloat())
                )
                if (frame.width() < 80f || frame.height() < 60f) frame.set(w * 0.05f, h * 0.5f, w * 0.95f, h * 0.9f)
            } else {
                frame.set(w * 0.06f, h * 0.24f, w * 0.94f, h * 0.56f)
            }
            initialised = true
        }
        cornerPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            Color.parseColor("#7C5CFF"), Color.parseColor("#00E0C6"), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = 22 * density
        val path = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            addRoundRect(frame, r, r, Path.Direction.CW)
        }
        canvas.drawPath(path, dimPaint)
        canvas.drawRoundRect(frame, r, r, edgePaint)

        val len = 28 * density
        val l = frame.left; val t = frame.top; val rr = frame.right; val b = frame.bottom
        val c = Path().apply {
            moveTo(l, t + len); lineTo(l, t + r * 0.6f); quadTo(l, t, l + r * 0.6f, t); lineTo(l + len, t)
            moveTo(rr - len, t); lineTo(rr - r * 0.6f, t); quadTo(rr, t, rr, t + r * 0.6f); lineTo(rr, t + len)
            moveTo(rr, b - len); lineTo(rr, b - r * 0.6f); quadTo(rr, b, rr - r * 0.6f, b); lineTo(rr - len, b)
            moveTo(l + len, b); lineTo(l + r * 0.6f, b); quadTo(l, b, l, b - r * 0.6f); lineTo(l, b - len)
        }
        canvas.drawPath(c, cornerPaint)
        if (System.currentTimeMillis() < pulseUntil) canvas.drawRoundRect(frame, r, r, pulsePaint)
    }

    // 0 = none, 1..4 = corners (TL, TR, BR, BL), 5 = move
    private var mode = 0
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragged = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val grab = 48 * density
                mode = when {
                    hypot(x - frame.left, y - frame.top) < grab -> 1
                    hypot(x - frame.right, y - frame.top) < grab -> 2
                    hypot(x - frame.right, y - frame.bottom) < grab -> 3
                    hypot(x - frame.left, y - frame.bottom) < grab -> 4
                    frame.contains(x, y) -> 5
                    else -> 0
                }
                lastX = x; lastY = y; downX = x; downY = y
                dragged = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(x - downX, y - downY) > 10 * density) dragged = true
                if (!dragged) return true
                val dx = x - lastX
                val dy = y - lastY
                lastX = x; lastY = y
                val min = 70 * density
                when (mode) {
                    1 -> { frame.left = (frame.left + dx).coerceIn(0f, frame.right - min); frame.top = (frame.top + dy).coerceIn(0f, frame.bottom - min) }
                    2 -> { frame.right = (frame.right + dx).coerceIn(frame.left + min, width.toFloat()); frame.top = (frame.top + dy).coerceIn(0f, frame.bottom - min) }
                    3 -> { frame.right = (frame.right + dx).coerceIn(frame.left + min, width.toFloat()); frame.bottom = (frame.bottom + dy).coerceIn(frame.top + min, height.toFloat()) }
                    4 -> { frame.left = (frame.left + dx).coerceIn(0f, frame.right - min); frame.bottom = (frame.bottom + dy).coerceIn(frame.top + min, height.toFloat()) }
                    5 -> {
                        val ox = dx.coerceIn(-frame.left, width - frame.right)
                        val oy = dy.coerceIn(-frame.top, height - frame.bottom)
                        frame.offset(ox, oy)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragged) onTap?.invoke(x, y)
                mode = 0
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
