package com.gashtiar.fastget

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlin.math.abs

/** Built-in player. Drag left/right to seek, double-tap a side to jump 10 s. */
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var label: TextView
    private var seeking = false
    private var startPos = 0L
    private var target = 0L
    private val hideLabel = Runnable { label.animate().alpha(0f).setDuration(250).start() }

    private fun fmt(ms: Long): String { val s = (ms.coerceAtLeast(0) / 1000); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    private lateinit var gestures: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: run { finish(); return }
        val p = ExoPlayer.Builder(this).build()
        player = p
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val view = PlayerView(this).apply { this.player = p; keepScreenOn = true }
        root.addView(view)
        label = TextView(this).apply {
            textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; alpha = 0f
            val d = resources.displayMetrics.density
            setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply { setColor(0xAA000000.toInt()); cornerRadius = 18 * d }
        }
        root.addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.seekTo(savedInstanceState?.getLong("pos") ?: 0L)
        p.playWhenReady = true

        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean { seeking = false; return false }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                val pl = player ?: return false
                val start = e1 ?: return false
                val moveX = e2.x - start.x
                if (!seeking) {
                    if (abs(moveX) < 30 * resources.displayMetrics.density || abs(moveX) < abs(e2.y - start.y)) return false
                    seeking = true; startPos = pl.currentPosition
                }
                // a full screen width = 90 seconds
                val dur = pl.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                target = (startPos + (moveX / root.width * 90_000).toLong()).coerceIn(0, dur)
                val diff = (target - startPos) / 1000
                show((if (diff >= 0) "+" else "−") + fmt(abs(diff) * 1000) + "  →  " + fmt(target), false)
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val pl = player ?: return false
                val fwd = e.x > root.width / 2f
                val dur = pl.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                pl.seekTo((pl.currentPosition + if (fwd) 10_000 else -10_000).coerceIn(0, dur))
                show(if (fwd) "⏩ +10" else "⏪ −10", true)
                return true
            }
        })
    }

    private fun show(t: String, autoHide: Boolean) {
        label.removeCallbacks(hideLabel); label.text = t; label.animate().cancel(); label.alpha = 1f
        if (autoHide) label.postDelayed(hideLabel, 600)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = ::gestures.isInitialized && gestures.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (seeking) { player?.seekTo(target); seeking = false; label.postDelayed(hideLabel, 400); return true }
        }
        if (seeking || handled) return true
        return super.dispatchTouchEvent(ev)
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); player?.let { outState.putLong("pos", it.currentPosition) } }
    override fun onStop() { super.onStop(); player?.pause() }
    override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
}
