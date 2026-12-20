package com.gashtiar.sadascan

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

/**
 * Two floating buttons, like Mobizen's bubble:
 *  ⚡ green  = automatic scanning
 *  ◉ white  = manual scanning (only when you press the shutter)
 * Drag either button to move them; ✕ hides them.
 */
class BubbleService : Service() {

    companion object {
        const val ACTION_STOP = "stop"
        const val ACTION_SHOW = "show"
        const val ACTION_HIDE = "hide"
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 7
        @Volatile var running = false

        fun send(c: Context, action: String) {
            if (!running) return
            runCatching { c.startService(Intent(c, BubbleService::class.java).setAction(action)) }
        }
    }

    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private lateinit var params: WindowManager.LayoutParams

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startAsForeground()
        addPanel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_SHOW -> panel?.visibility = View.VISIBLE
            ACTION_HIDE -> panel?.visibility = View.GONE
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "دوگمەکانی سکان", NotificationManager.IMPORTANCE_LOW))
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, BubbleService::class.java).setAction(ACTION_STOP), flags)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_scan)
            .setContentTitle("سکانی سادە چالاکە")
            .setContentText("⚡ خۆکار · ◉ دەستی")
            .setContentIntent(open)
            .addAction(0, "وەستاندن", stop)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
    }

    private fun bubble(label: String, bg: Int, fg: Int, size: Int, textSp: Float) = TextView(this).apply {
        text = label
        textSize = textSp
        setTextColor(fg)
        gravity = Gravity.CENTER
        background = Ui.circle(bg, this@BubbleService, 0x55FFFFFF)
        elevation = dp(8).toFloat()
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addPanel() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(8))
            background = Ui.round(0xAA0B0F14.toInt(), 40, this@BubbleService)
        }
        val auto = bubble("⚡", Ui.GREEN, 0xFF06210F.toInt(), 56, 24f)
        val manual = bubble("◉", 0xFFFFFFFF.toInt(), 0xFF0B0F14.toInt(), 56, 26f)
        val close = bubble("✕", 0xFF2A3038.toInt(), Ui.TEXT, 30, 13f)
        col.addView(auto)
        col.addView(manual)
        col.addView(close)

        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val sp = getSharedPreferences("p", MODE_PRIVATE)
            x = sp.getInt("x", resources.displayMetrics.widthPixels - dp(76))
            y = sp.getInt("y", resources.displayMetrics.heightPixels / 3)
        }

        dragOrClick(auto) { ScanActivity.open(this, true) }
        dragOrClick(manual) { ScanActivity.open(this, false) }
        dragOrClick(close) { stopSelf() }

        wm.addView(col, params)
        panel = col
    }

    /** Tap = action, drag = move the whole panel. */
    @SuppressLint("ClickableViewAccessibility")
    private fun dragOrClick(v: View, onClick: () -> Unit) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var sx = 0; var sy = 0; var dx = 0f; var dy = 0f; var moved = false
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = params.x; sy = params.y; dx = e.rawX; dy = e.rawY; moved = false
                    view.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val mx = e.rawX - dx; val my = e.rawY - dy
                    if (moved || abs(mx) > slop || abs(my) > slop) {
                        moved = true
                        params.x = (sx + mx).toInt().coerceAtLeast(0)
                        params.y = (sy + my).toInt().coerceAtLeast(0)
                        panel?.let { runCatching { wm.updateViewLayout(it, params) } }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    if (moved) {
                        getSharedPreferences("p", MODE_PRIVATE).edit().putInt("x", params.x).putInt("y", params.y).apply()
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        onClick()
                    }
                }
            }
            true
        }
    }
}
