package com.gashtiar.floatscan

import android.animation.ValueAnimator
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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.hypot

/**
 * Foreground service that keeps a draggable floating bubble on screen
 * (like a screen-recorder button). Tapping it opens [CaptureActivity].
 */
class BubbleService : Service() {

    companion object {
        const val ACTION_STOP = "com.gashtiar.floatscan.STOP"
        const val ACTION_SHOW = "com.gashtiar.floatscan.SHOW"
        const val ACTION_HIDE = "com.gashtiar.floatscan.HIDE"
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 7

        @Volatile
        var running = false
            private set

        fun start(c: Context) {
            ContextCompat.startForegroundService(c, Intent(c, BubbleService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, BubbleService::class.java))
        }

        fun send(c: Context, action: String) {
            if (!running) return
            try {
                c.startService(Intent(c, BubbleService::class.java).setAction(action))
            } catch (_: Exception) {
            }
        }
    }

    private lateinit var wm: WindowManager
    private var bubble: ImageView? = null
    private var closeTarget: FrameLayout? = null
    private lateinit var params: WindowManager.LayoutParams
    private val handler = Handler(Looper.getMainLooper())
    private var snapAnim: ValueAnimator? = null
    private val dim = Runnable { bubble?.animate()?.alpha(0.6f)?.setDuration(400)?.start() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val bubbleSize get() = dp(60)
    private val screenW get() = resources.displayMetrics.widthPixels
    private val screenH get() = resources.displayMetrics.heightPixels

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startAsForeground()
        addBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_SHOW -> bubble?.let {
                it.visibility = View.VISIBLE
                it.alpha = 1f
                scheduleDim()
            }
            ACTION_HIDE -> bubble?.visibility = View.GONE
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        snapAnim?.cancel()
        bubble?.let { runCatching { wm.removeView(it) } }
        closeTarget?.let { runCatching { wm.removeView(it) } }
        bubble = null
        closeTarget = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notification

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "دوگمەی سکان", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BubbleService::class.java).setAction(ACTION_STOP), flags
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_scan)
            .setContentTitle("سکانی خێرا چالاکە")
            .setContentText("دوگمە بازنەییەکە دابگرە بۆ سکانکردنی نووسین")
            .setContentIntent(open)
            .addAction(0, "ناچالاککردن", stop)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // ---------------------------------------------------------------- bubble

    @Suppress("DEPRECATION")
    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val size = bubbleSize
        val v = ImageView(this).apply {
            setImageResource(R.drawable.ic_scan)
            background = ContextCompat.getDrawable(this@BubbleService, R.drawable.bubble_bg)
            val p = dp(15)
            setPadding(p, p, p, p)
            elevation = dp(8).toFloat()
        }
        params = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val sx = Prefs.bubbleX(this@BubbleService)
            val sy = Prefs.bubbleY(this@BubbleService)
            x = if (sx >= 0) sx.coerceIn(0, screenW - size) else screenW - size
            y = if (sy >= 0) sy.coerceIn(0, screenH - size) else screenH / 3
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        v.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0
            var startY = 0
            var downX = 0f
            var downY = 0f
            var moved = false

            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        handler.removeCallbacks(dim)
                        snapAnim?.cancel()
                        view.animate().cancel()
                        view.alpha = 1f
                        view.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).start()
                        startX = params.x
                        startY = params.y
                        downX = e.rawX
                        downY = e.rawY
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (!moved && hypot(dx, dy) > slop) {
                            moved = true
                            showCloseTarget()
                        }
                        if (moved) {
                            params.x = startX + dx.toInt()
                            params.y = startY + dy.toInt()
                            runCatching { wm.updateViewLayout(view, params) }
                            highlightClose(isOverClose())
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        if (!moved) {
                            if (e.actionMasked == MotionEvent.ACTION_UP) openScanner()
                        } else {
                            val close = isOverClose()
                            hideCloseTarget()
                            if (close) {
                                stopSelf()
                                return true
                            }
                            snapToEdge()
                        }
                        scheduleDim()
                    }
                }
                return true
            }
        })

        wm.addView(v, params)
        bubble = v
        v.scaleX = 0f
        v.scaleY = 0f
        v.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator()).setDuration(350).start()
        scheduleDim()
    }

    private fun scheduleDim() {
        handler.removeCallbacks(dim)
        handler.postDelayed(dim, 3000)
    }

    private fun snapToEdge() {
        val size = bubbleSize
        val targetX = if (params.x + size / 2 < screenW / 2) 0 else screenW - size
        params.y = params.y.coerceIn(dp(24), screenH - size - dp(24))
        snapAnim = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 320
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                params.x = it.animatedValue as Int
                bubble?.let { b -> runCatching { wm.updateViewLayout(b, params) } }
            }
            start()
        }
        Prefs.setBubble(this, targetX, params.y)
    }

    private fun openScanner() {
        val i = Intent(this, CaptureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try {
            startActivity(i)
        } catch (e: Exception) {
            // fall back through a PendingIntent (works on stricter Android versions)
            runCatching {
                PendingIntent.getActivity(
                    this, 2, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ).send()
            }
        }
    }

    // ---------------------------------------------------------------- close target

    private fun showCloseTarget() {
        if (closeTarget != null) {
            closeTarget?.visibility = View.VISIBLE
            return
        }
        val size = dp(64)
        val frame = FrameLayout(this).apply {
            background = ContextCompat.getDrawable(this@BubbleService, R.drawable.close_bg)
            addView(ImageView(this@BubbleService).apply {
                setImageResource(R.drawable.ic_close)
                val p = dp(18)
                setPadding(p, p, p, p)
            }, FrameLayout.LayoutParams(size, size))
        }
        val lp = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(56)
        }
        runCatching { wm.addView(frame, lp) }
        closeTarget = frame
        frame.alpha = 0f
        frame.animate().alpha(1f).setDuration(150).start()
    }

    private fun hideCloseTarget() {
        closeTarget?.visibility = View.GONE
        closeTarget?.scaleX = 1f
        closeTarget?.scaleY = 1f
    }

    private fun highlightClose(on: Boolean) {
        val s = if (on) 1.3f else 1f
        closeTarget?.animate()?.scaleX(s)?.scaleY(s)?.setDuration(100)?.start()
    }

    private fun isOverClose(): Boolean {
        val size = bubbleSize
        val bx = params.x + size / 2f
        val by = params.y + size / 2f
        val cx = screenW / 2f
        val cy = screenH - dp(56) - dp(32).toFloat()
        return hypot(bx - cx, by - cy) < dp(80)
    }
}
