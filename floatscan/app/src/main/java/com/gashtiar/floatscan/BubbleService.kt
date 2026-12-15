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
        const val ACTION_GRANT = "com.gashtiar.floatscan.GRANT"
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 7

        @Volatile
        var running = false
            private set

        /** Set by our pages when they really open (some phones silently block opening them from a bubble). */
        @Volatile var openedAt = 0L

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
            ACTION_GRANT -> onGranted(intent)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        stopProjection()
        hideMenu(); hideResult()
        handler.removeCallbacksAndMessages(null)
        snapAnim?.cancel()
        bubble?.let { runCatching { wm.removeView(it) } }
        closeTarget?.let { runCatching { wm.removeView(it) } }
        bubble = null
        closeTarget = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notification

    private fun startAsForeground(withProjection: Boolean = false) {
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
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                (if (withProjection) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0))
        } else if (Build.VERSION.SDK_INT >= 29 && withProjection) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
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
                            hideMenu()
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
                            if (e.actionMasked == MotionEvent.ACTION_UP) toggleMenu()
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

    /** If the page did not open, Android (Xiaomi, Oppo, Vivo, realme…) blocked it: tell the user how to allow it. */
    private fun watchOpen() {
        val asked = System.currentTimeMillis()
        handler.postDelayed({
            if (openedAt < asked) {
                android.widget.Toast.makeText(this,
                    "مۆبایلەکەت ڕێگەی نەدا. ئەپی «سکانی خێرا» بکەرەوە و دوگمەی «ڕێگەدان بە کردنەوە لە پاشبنەما» دابگرە.",
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }, 1800)
    }

    private fun openScanner() {
        watchOpen()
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

    // ---------------------------------------------------------------- two choices: camera / screen

    private var menu: android.widget.LinearLayout? = null
    private val autoHideMenu = Runnable { hideMenu() }

    private fun toggleMenu() { if (menu != null) hideMenu() else showMenu() }

    private fun pill(text: String, onClick: () -> Unit) = android.widget.TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(android.graphics.Color.WHITE)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(24).toFloat(); setColor(0xF0141B2D.toInt()); setStroke(dp(1), 0xFF5EE0C4.toInt())
        }
        setPadding(dp(18), dp(12), dp(18), dp(12))
        elevation = dp(6).toFloat()
        setOnClickListener { onClick() }
    }

    private fun showMenu() {
        hideMenu()
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(pill("📷  سکان بە کامێرا") { hideMenu(); openScanner() })
            addView(android.view.View(context), android.widget.LinearLayout.LayoutParams(1, dp(8)))
            addView(pill("🖥  سکانی شاشە") { hideMenu(); scanScreen() })
        }
        val onLeft = params.x + bubbleSize / 2 < screenW / 2
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = (params.y - dp(16)).coerceAtLeast(dp(24))
            x = if (onLeft) params.x + bubbleSize + dp(6) else 0
        }
        box.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) hideMenu(); false }
        try { wm.addView(box, lp) } catch (e: Exception) {
            android.widget.Toast.makeText(this, "مینیو نەکرایەوە: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            openScanner(); return
        }
        if (!onLeft) {
            // place it just left of the bubble once its width is known
            box.post {
                lp.x = (params.x - box.width - dp(6)).coerceAtLeast(0)
                runCatching { wm.updateViewLayout(box, lp) }
            }
        }
        menu = box
        box.alpha = 0f; box.animate().alpha(1f).setDuration(120).start()
        handler.removeCallbacks(autoHideMenu); handler.postDelayed(autoHideMenu, 5000)
    }

    private fun hideMenu() {
        handler.removeCallbacks(autoHideMenu)
        menu?.let { runCatching { wm.removeView(it) } }
        menu = null
    }

    // ---------------------------------------------------------------- screen scan (only when the button is pressed)

    private var projection: android.media.projection.MediaProjection? = null
    private var display: android.hardware.display.VirtualDisplay? = null
    private var reader: android.media.ImageReader? = null
    @Volatile private var latest: android.media.Image? = null
    private var scanAfterGrant = false
    private var busy = false
    private var tone: android.media.ToneGenerator? = null

    private fun scanScreen() {
        if (busy) return
        if (projection == null) {
            scanAfterGrant = true
            watchOpen()
            val i = Intent(this, ScreenGrantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(i) } catch (_: Exception) {
                runCatching { PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE).send() }
            }
            return
        }
        capture()
    }

    private fun onGranted(intent: Intent) {
        val code = intent.getIntExtra("code", 0)
        @Suppress("DEPRECATION")
        val data: Intent = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("data", Intent::class.java) else intent.getParcelableExtra("data")) ?: return
        try {
            startAsForeground(withProjection = true)
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
            val mp = mpm.getMediaProjection(code, data) ?: return
            mp.registerCallback(object : android.media.projection.MediaProjection.Callback() {
                override fun onStop() { handler.post { stopProjection() } }
            }, handler)
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            val r = android.media.ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 3)
            r.setOnImageAvailableListener({ rd ->
                // keep only the newest frame (no copying until the user presses scan)
                val img = runCatching { rd.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                synchronized(this) { latest?.close(); latest = img }
            }, handler)
            display = mp.createVirtualDisplay("FloatScanScreen", m.widthPixels, m.heightPixels, m.densityDpi,
                android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
            projection = mp; reader = r
            if (scanAfterGrant) { scanAfterGrant = false; handler.postDelayed({ capture() }, 600) }
        } catch (e: Exception) {
            stopProjection()
            android.widget.Toast.makeText(this, "سکانی شاشە نەکرا: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun stopProjection() {
        runCatching { display?.release() }; display = null
        synchronized(this) { runCatching { latest?.close() }; latest = null }
        runCatching { reader?.close() }; reader = null
        runCatching { projection?.stop() }; projection = null
    }

    private fun capture() {
        if (busy) return
        busy = true
        hideResult(); hideMenu()
        bubble?.visibility = View.INVISIBLE            // keep the bubble out of the picture
        handler.postDelayed({
            val bmp = synchronized(this) { latest?.let { toBitmap(it) } }
            bubble?.visibility = View.VISIBLE
            bubble?.alpha = 1f
            if (bmp == null) {
                busy = false
                android.widget.Toast.makeText(this, "شاشە نەگیرا — دووبارە هەوڵ بدەوە", android.widget.Toast.LENGTH_SHORT).show()
                return@postDelayed
            }
            bubble?.animate()?.rotationBy(360f)?.setDuration(900)?.start()
            Thread {
                val res = runCatching { Ocr.scan(this, bmp, Prefs.lang(this)) }.getOrNull()
                handler.post {
                    busy = false
                    bubble?.animate()?.cancel(); bubble?.rotation = 0f
                    val text = res?.text?.trim().orEmpty()
                    if (text.isEmpty()) {
                        android.widget.Toast.makeText(this, "هیچ نووسینێک نەدۆزرایەوە", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("FloatScan", text))
                        if (Prefs.sound(this)) runCatching {
                            if (tone == null) tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80)
                            tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120)
                        }
                        showResult(text, res?.isBarcode == true)
                    }
                    scheduleDim()
                }
            }.start()
        }, 350)
    }

    private fun toBitmap(img: android.media.Image): android.graphics.Bitmap? = try {
        val plane = img.planes[0]
        val rowPad = plane.rowStride - plane.pixelStride * img.width
        val full = android.graphics.Bitmap.createBitmap(img.width + rowPad / plane.pixelStride, img.height, android.graphics.Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer.rewind())
        // drop the padding and the status bar
        val top = dp(26)
        android.graphics.Bitmap.createBitmap(full, 0, top, img.width, img.height - top)
    } catch (_: Exception) { null }

    // ---------------------------------------------------------------- result panel

    private var result: View? = null

    private fun showResult(text: String, isBarcode: Boolean) {
        hideResult()
        val panel = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(22).toFloat(); setColor(0xF5101626.toInt()); setStroke(dp(1), 0xFF5EE0C4.toInt())
            }
            setPadding(dp(16), dp(14), dp(16), dp(12))
            elevation = dp(10).toFloat()
            addView(android.widget.TextView(context).apply {
                this.text = if (isBarcode) "✓ بارکۆد خوێندرایەوە و کۆپی کرا" else "✓ نووسینی شاشە کۆپی کرا"
                setTextColor(0xFF5EE0C4.toInt()); textSize = 15f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            addView(android.widget.ScrollView(context).apply {
                addView(android.widget.TextView(context).apply {
                    this.text = text; setTextColor(android.graphics.Color.WHITE); textSize = 15f
                    setLineSpacing(0f, 1.25f); setPadding(0, dp(8), 0, dp(8))
                })
            }, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                addView(pill("🖥 سکانی دووبارە") { capture() }, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                addView(pill("✕ داخستن") { hideResult() }, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        val lp = WindowManager.LayoutParams(
            screenW - dp(24), (screenH * 0.42f).toInt(), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(24) }
        runCatching { wm.addView(panel, lp) }
        result = panel
        panel.translationY = dp(40).toFloat(); panel.alpha = 0f
        panel.animate().translationY(0f).alpha(1f).setDuration(180).start()
    }

    private fun hideResult() {
        result?.let { runCatching { wm.removeView(it) } }
        result = null
    }
}
