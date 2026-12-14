package com.gashtiar.subtrans

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Captures the screen (MediaProjection), reads the subtitle area with ML Kit,
 * translates it to Kurdish Sorani and shows it in a floating overlay.
 * A draggable bubble toggles translation on/off.
 */
class TranslateService : Service() {

    companion object {
        const val ACTION_STOP = "com.gashtiar.subtrans.STOP"
        const val ACTION_EDIT_REGION = "com.gashtiar.subtrans.EDIT_REGION"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "subtrans"
        private const val NOTIF_ID = 9
        private const val CAPTURE_SCALE = 0.6f
        private const val INTERVAL_MS = 600L

        @Volatile
        var running = false
            private set

        fun stop(c: Context) = c.stopService(Intent(c, TranslateService::class.java))
    }

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private lateinit var bgThread: HandlerThread
    private lateinit var bg: Handler

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private lateinit var ocr: ScriptOcr
    private var autoIndex = 0
    private var autoMisses = 0
    private var lastScriptSetting = ""

    private var bubble: ImageView? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var closeTarget: FrameLayout? = null
    private var sub: TextView? = null
    private lateinit var subParams: WindowManager.LayoutParams
    private var snapAnim: ValueAnimator? = null

    @Volatile private var active = true
    private var lastSource = ""
    private var lastSeen = 0L

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val bubbleSize get() = dp(56)
    private val screenW get() = resources.displayMetrics.widthPixels
    private val screenH get() = resources.displayMetrics.heightPixels

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        bgThread = HandlerThread("subtrans").also { it.start() }
        bg = Handler(bgThread.looper)
        ocr = ScriptOcr(applicationContext).also {
            it.onDownload = { lang ->
                main.post { showSub("⏬ مۆدێلی زمان دادەبەزێت ($lang)... تکایە چاوەڕێ بکە") }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_EDIT_REGION) {
            if (projection != null) main.post { showRegionEditor() }
            return START_NOT_STICKY
        }
        if (projection == null) {
            startAsForeground()
            val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
            val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
            if (code != Activity.RESULT_OK || data == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            try {
                startCapture(code, data)
            } catch (e: Exception) {
                Toast.makeText(this, "تۆمارکردنی شاشە دەستی پێنەکرد: ${e.message}", Toast.LENGTH_LONG).show()
                stopSelf()
                return START_NOT_STICKY
            }
            addSubtitleView()
            addBubble()
            startAudio()
            bg.postDelayed(tick, 800)
            Toast.makeText(
                this, "پەنجە لەسەر دوگمە بازنەییەکە ڕابگرە بۆ دیاریکردنی شوێنی کاپشنی ڤیدیۆکە",
                Toast.LENGTH_LONG
            ).show()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        bg.removeCallbacksAndMessages(null)
        main.removeCallbacksAndMessages(null)
        snapAnim?.cancel()
        runCatching { audio?.stop() }
        audio = null
        display?.release()
        reader?.close()
        runCatching { projection?.stop() }
        projection = null
        bg.post { ocr.close() }
        listOf<View?>(bubble, closeTarget, sub, editor).forEach { v -> v?.let { runCatching { wm.removeView(it) } } }
        bgThread.quitSafely()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Screen rotated (e.g. full-screen video): resize the capture.
        main.postDelayed({
            resizeCapture()
            sub?.let {
                subParams.width = (screenW * 0.92f).toInt()
                subParams.y = defaultSubY()
                runCatching { wm.updateViewLayout(it, subParams) }
            }
            bubble?.let {
                bubbleParams.x = if (bubbleParams.x > screenW / 2) screenW - bubbleSize else 0
                bubbleParams.y = bubbleParams.y.coerceIn(0, screenH - bubbleSize)
                runCatching { wm.updateViewLayout(it, bubbleParams) }
            }
        }, 300)
    }

    // ------------------------------------------------------------------ foreground

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "وەرگێڕی شاشە", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TranslateService::class.java).setAction(ACTION_STOP), flags
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_translate)
            .setContentTitle("وەرگێڕی شاشە چالاکە")
            .setContentText("سەبتایتڵ دەخوێنێتەوە و دەیکات بە کوردی")
            .setContentIntent(open)
            .addAction(0, "ناچالاککردن", stop)
            .setOngoing(true)
            .build()
        val micOk = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= 30 && micOk && Prefs.listen(this) && runCatching {
                startForeground(
                    NOTIF_ID, n,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            }.isSuccess
        ) {
            // started with microphone type
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // ------------------------------------------------------------------ capture

    @Suppress("DEPRECATION")
    private fun realMetrics(): DisplayMetrics {
        val dm = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(dm)
        return dm
    }

    private fun captureSize(): Triple<Int, Int, Int> {
        val dm = realMetrics()
        val w = max(2, (dm.widthPixels * CAPTURE_SCALE).toInt() / 2 * 2)
        val h = max(2, (dm.heightPixels * CAPTURE_SCALE).toInt() / 2 * 2)
        val dpi = max(1, (dm.densityDpi * CAPTURE_SCALE).toInt())
        return Triple(w, h, dpi)
    }

    private fun startCapture(code: Int, data: Intent) {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = mpm.getMediaProjection(code, data) ?: throw IllegalStateException("no projection")
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { stopSelf() }
            }
        }, main)
        projection = p
        val (w, h, dpi) = captureSize()
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        display = p.createVirtualDisplay(
            "subtrans", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, bg
        )
    }

    private fun resizeCapture() {
        val d = display ?: return
        val (w, h, dpi) = captureSize()
        val old = reader
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        d.resize(w, h, dpi)
        d.surface = r.surface
        bg.post { old?.close() }
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                if (active) processFrame()
            } catch (_: Throwable) {
            }
            bg.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun grabBitmap(): Bitmap? {
        val img = reader?.acquireLatestImage() ?: return null
        try {
            val plane = img.planes[0]
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * img.width
            val full = Bitmap.createBitmap(
                img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888
            )
            full.copyPixelsFromBuffer(plane.buffer)
            return if (full.width != img.width) Bitmap.createBitmap(full, 0, 0, img.width, img.height) else full
        } finally {
            img.close()
        }
    }

    private val timeRegex = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?(\\s*/\\s*\\d{1,2}:\\d{2}(:\\d{2})?)?$")

    private fun isSubtitleLine(s: String, cjk: Boolean): Boolean {
        val t = s.trim()
        if (t.isEmpty()) return false
        if (timeRegex.matches(t)) return false
        return t.count { it.isLetter() } >= (if (cjk) 1 else 2)
    }

    private fun processFrame() {
        if (editing) return
        val bmp = grabBitmap() ?: return
        val landscape = bmp.width > bmp.height
        val fr = Prefs.region(this, landscape)
        val cl = (fr.left * bmp.width).toInt().coerceIn(0, bmp.width - 8)
        val ct = (fr.top * bmp.height).toInt().coerceIn(0, bmp.height - 8)
        val cr = (fr.right * bmp.width).toInt().coerceIn(cl + 8, bmp.width)
        val cb = (fr.bottom * bmp.height).toInt().coerceIn(ct + 8, bmp.height)
        val crop = Bitmap.createBitmap(bmp, cl, ct, cr - cl, cb - ct)
        val ccOnly = Prefs.captionsOnly(this)

        val src = Prefs.src(this)
        val dst = Prefs.dst(this)
        val setting = Languages.find(src).ocr
        if (src + dst != lastScriptSetting) {
            main.post { audio?.checkLanguage() }
            lastScriptSetting = src + dst
            autoIndex = 0
            autoMisses = 0
            lastSource = ""
        }
        val auto = setting == "auto"
        val script = if (auto) Scripts.autoCycle[autoIndex] else setting
        val cjk = Scripts.isCjk(script)
        val lines = ocr.lines(crop, script)
            .filter { isSubtitleLine(it.text, cjk) }
            .filter { !ccOnly || it.box == null || isCaptionStyle(crop, it.box) }
            .map { it.text }
        val source = lines.joinToString(if (cjk) "" else " ").replace(Regex("\\s+"), " ").trim()

        val now = SystemClock.elapsedRealtime()
        if (source.isEmpty()) {
            // auto mode: no text with this script for a while → try the next script
            if (auto && ++autoMisses >= 3) {
                autoMisses = 0
                autoIndex = (autoIndex + 1) % Scripts.autoCycle.size
            }
            if (now - lastSeen > 1800 && now - lastSpeechAt > 5000) main.post { showSub(null) }
            return
        }
        lastSeen = now
        lastCaptionAt = now
        autoMisses = 0
        if (similar(source, lastSource)) return
        lastSource = source

        val translated = translate(source, src, dst)
        if (translated == Translator.OTHER_LANGUAGE) return
        main.post { showSub(translated ?: "⚠️ وەرگێڕان نەکرا، ئینتەرنێت بپشکنە") }
    }

    /** AI (Gemini or Claude, if an API key is set) for natural translations, otherwise Google Translate. */
    private fun translate(text: String, src: String, dst: String): String? {
        val key = Prefs.apiKey(this)
        if (key.isNotEmpty()) {
            val fromName = if (src == Lang.AUTO_CODE) "auto" else Languages.find(src).en
            val toName = Languages.find(dst).en
            val r = Translator.translateAI(key, text, fromName, toName)
            if (r != null) return r
        }
        return Translator.translate(text, src, dst)
    }

    // ------------------------------------------------------------------ audio (no captions)

    private var audio: AudioListener? = null
    @Volatile private var lastCaptionAt = 0L
    @Volatile private var lastSpeechAt = 0L

    private fun speechLocale(): String = when (val c = Prefs.src(this)) {
        Lang.AUTO_CODE -> "en-US"
        "iw" -> "he"
        "jw" -> "jv"
        else -> c
    }

    private fun startAudio() {
        if (Build.VERSION.SDK_INT < 33) return
        if (!Prefs.listen(this)) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        if (!AudioListener.supported(this)) return
        val p = projection ?: return
        try {
            audio = AudioListener(this, p, { speechLocale() }, { text -> onSpeech(text) }, { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }).also { it.start() }
        } catch (e: Throwable) {
            runCatching { audio?.stop() }
            audio = null
        }
    }

    /** Speech heard in the video: used only when no captions are on screen. */
    private fun onSpeech(text: String) {
        if (!active || editing) return
        if (SystemClock.elapsedRealtime() - lastCaptionAt < 3000) return
        val src = Prefs.src(this)
        val dst = Prefs.dst(this)
        bg.post {
            val tr = translate(text, src, dst)
            if (tr != null && tr != Translator.OTHER_LANGUAGE) {
                lastSpeechAt = SystemClock.elapsedRealtime()
                main.post { showSub("🔊 $tr") }
            }
        }
    }

    /**
     * Video captions (YouTube CC etc.) are light text on a dark box and are
     * centred. Everything else on screen (titles, comments, buttons) is not.
     */
    private fun isCaptionStyle(bmp: Bitmap, box: Rect): Boolean {
        val padX = (box.height() * 0.4f).toInt()
        val padY = (box.height() * 0.15f).toInt()
        val l = (box.left - padX).coerceAtLeast(0)
        val t = (box.top - padY).coerceAtLeast(0)
        val r = (box.right + padX).coerceAtMost(bmp.width)
        val b = (box.bottom + padY).coerceAtMost(bmp.height)
        if (r - l < 6 || b - t < 6) return false
        var dark = 0
        var bright = 0
        var total = 0
        val stepX = max(1, (r - l) / 48)
        val stepY = max(1, (b - t) / 12)
        var y = t
        while (y < b) {
            var x = l
            while (x < r) {
                val c = bmp.getPixel(x, y)
                val lum = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                if (lum < 85f) dark++ else if (lum > 185f) bright++
                total++
                x += stepX
            }
            y += stepY
        }
        if (total == 0) return false
        val darkShare = dark.toFloat() / total
        val brightShare = bright.toFloat() / total
        val centre = (box.left + box.right) / 2f
        val centred = abs(centre - bmp.width / 2f) < bmp.width * 0.22f
        return darkShare >= 0.30f && brightShare >= 0.03f && centred
    }

    private fun similar(a: String, b: String): Boolean {
        if (a.equals(b, ignoreCase = true)) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val x = a.lowercase().take(200)
        val y = b.lowercase().take(200)
        val prev = IntArray(y.length + 1) { it }
        val cur = IntArray(y.length + 1)
        for (i in 1..x.length) {
            cur[0] = i
            for (j in 1..y.length) {
                val cost = if (x[i - 1] == y[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[y.length].toFloat() / max(x.length, y.length) < 0.15f
    }

    // ------------------------------------------------------------------ overlays

    @Suppress("DEPRECATION")
    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    private fun defaultSubY(): Int {
        val saved = Prefs.subY(this)
        if (saved >= 0) return saved.coerceIn(0, screenH - dp(60))
        val landscape = screenW > screenH
        if (landscape) return dp(16)
        val r = Prefs.region(this, false)
        return (r.bottom * realMetrics().heightPixels).toInt().coerceIn(dp(40), screenH - dp(120))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addSubtitleView() {
        val tv = TextView(this).apply {
            setBackgroundResource(R.drawable.sub_bg)
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.textSize(this@TranslateService).toFloat())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setShadowLayer(4f, 0f, 1f, 0xFF000000.toInt())
            val p = dp(12)
            setPadding(p, dp(8), p, dp(8))
            maxLines = 5
            visibility = View.GONE
        }
        subParams = WindowManager.LayoutParams(
            (screenW * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = defaultSubY()
        }
        // drag vertically to move it
        tv.setOnTouchListener(object : View.OnTouchListener {
            var startY = 0
            var downY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { startY = subParams.y; downY = e.rawY }
                    MotionEvent.ACTION_MOVE -> {
                        subParams.y = (startY + (e.rawY - downY).toInt()).coerceIn(0, screenH - v.height)
                        runCatching { wm.updateViewLayout(v, subParams) }
                    }
                    MotionEvent.ACTION_UP -> Prefs.setSubY(this@TranslateService, subParams.y)
                }
                return true
            }
        })
        wm.addView(tv, subParams)
        sub = tv
    }

    private fun showSub(text: String?) {
        val tv = sub ?: return
        if (text.isNullOrBlank() || !active) {
            if (tv.visibility == View.VISIBLE) {
                tv.animate().alpha(0f).setDuration(200).withEndAction { tv.visibility = View.GONE }.start()
            }
            return
        }
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.textSize(this).toFloat())
        tv.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        tv.text = text
        if (tv.visibility != View.VISIBLE) {
            tv.alpha = 0f
            tv.visibility = View.VISIBLE
        }
        tv.animate().cancel()
        tv.animate().alpha(1f).setDuration(150).start()
    }

    // ------------------------------------------------------------------ caption area editor

    private var editor: View? = null
    @Volatile private var editing = false

    private fun showRegionEditor() {
        if (editor != null) return
        editing = true
        showSub(null)
        val dm = realMetrics()
        val landscape = dm.widthPixels > dm.heightPixels
        val fr = Prefs.region(this, landscape)

        val root = FrameLayout(this)
        val rv = RegionView(this).apply {
            initialFrame = android.graphics.RectF(
                fr.left * dm.widthPixels, fr.top * dm.heightPixels,
                fr.right * dm.widthPixels, fr.bottom * dm.heightPixels
            )
        }
        root.addView(rv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val hint = TextView(this).apply {
            text = "چوارچێوەکە بخەرە سەر شوێنی کاپشنی ناو ڤیدیۆکە\nگۆشەکان ڕابکێشە بۆ گەورە و بچووککردن"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.sub_bg)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        root.addView(hint, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = dp(36) })

        val bar = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun button(label: String, color: Int, onClick: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(26), dp(12), dp(26), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener { onClick() }
        }
        bar.addView(button("✓ پاشەکەوت", 0xFF19C37D.toInt()) {
            val loc = IntArray(2)
            rv.getLocationOnScreen(loc)
            val f = rv.frameRect()
            f.offset(loc[0].toFloat(), loc[1].toFloat())
            val m = realMetrics()
            Prefs.setRegion(
                this, m.widthPixels > m.heightPixels,
                android.graphics.RectF(
                    (f.left / m.widthPixels).coerceIn(0f, 1f), (f.top / m.heightPixels).coerceIn(0f, 1f),
                    (f.right / m.widthPixels).coerceIn(0f, 1f), (f.bottom / m.heightPixels).coerceIn(0f, 1f)
                )
            )
            Toast.makeText(this, "شوێنی کاپشن پاشەکەوت کرا ✓", Toast.LENGTH_SHORT).show()
            closeEditor()
        })
        bar.addView(android.widget.Space(this), android.widget.LinearLayout.LayoutParams(dp(14), 1))
        bar.addView(button("پاشگەزبوونەوە", 0x66FFFFFF) { closeEditor() })
        root.addView(bar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(40) })

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching { wm.addView(root, lp) }
        editor = root
    }

    private fun closeEditor() {
        editor?.let { runCatching { wm.removeView(it) } }
        editor = null
        lastSource = ""
        editing = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val size = bubbleSize
        val v = ImageView(this).apply {
            setImageResource(R.drawable.ic_translate)
            setBackgroundResource(R.drawable.bubble_bg)
            val p = dp(14)
            setPadding(p, p, p, p)
            elevation = dp(8).toFloat()
        }
        bubbleParams = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val sx = Prefs.bubbleX(this@TranslateService)
            val sy = Prefs.bubbleY(this@TranslateService)
            x = if (sx >= 0) sx.coerceIn(0, screenW - size) else screenW - size
            y = if (sy >= 0) sy.coerceIn(0, screenH - size) else screenH / 4
        }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        v.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0
            var startY = 0
            var downX = 0f
            var downY = 0f
            var moved = false
            var longPressed = false
            val longPress = Runnable {
                if (!moved) {
                    longPressed = true
                    bubble?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    showRegionEditor()
                }
            }
            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        longPressed = false
                        main.postDelayed(longPress, 600)
                        snapAnim?.cancel()
                        view.alpha = 1f
                        view.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).start()
                        startX = bubbleParams.x; startY = bubbleParams.y
                        downX = e.rawX; downY = e.rawY
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (!moved && hypot(dx, dy) > slop) {
                            moved = true
                            main.removeCallbacks(longPress)
                            showCloseTarget()
                        }
                        if (moved) {
                            bubbleParams.x = startX + dx.toInt()
                            bubbleParams.y = startY + dy.toInt()
                            runCatching { wm.updateViewLayout(view, bubbleParams) }
                            closeTarget?.animate()?.scaleX(if (overClose()) 1.3f else 1f)
                                ?.scaleY(if (overClose()) 1.3f else 1f)?.setDuration(100)?.start()
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(longPress)
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        if (longPressed) {
                            // handled by the long press (caption area editor)
                        } else if (!moved) {
                            if (e.actionMasked == MotionEvent.ACTION_UP) toggle()
                        } else {
                            val close = overClose()
                            closeTarget?.visibility = View.GONE
                            if (close) {
                                stopSelf()
                                return true
                            }
                            snapToEdge()
                        }
                    }
                }
                return true
            }
        })
        wm.addView(v, bubbleParams)
        bubble = v
    }

    private fun toggle() {
        active = !active
        bubble?.setBackgroundResource(if (active) R.drawable.bubble_bg else R.drawable.bubble_off)
        if (!active) showSub(null) else lastSource = ""
        Toast.makeText(
            this, if (active) "وەرگێڕان دەستی پێکردەوە ▶" else "وەرگێڕان ڕاگیرا ⏸", Toast.LENGTH_SHORT
        ).show()
    }

    private fun snapToEdge() {
        val size = bubbleSize
        val targetX = if (bubbleParams.x + size / 2 < screenW / 2) 0 else screenW - size
        bubbleParams.y = bubbleParams.y.coerceIn(dp(24), screenH - size - dp(24))
        snapAnim = ValueAnimator.ofInt(bubbleParams.x, targetX).apply {
            duration = 300
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                bubbleParams.x = it.animatedValue as Int
                bubble?.let { b -> runCatching { wm.updateViewLayout(b, bubbleParams) } }
            }
            start()
        }
        Prefs.setBubble(this, targetX, bubbleParams.y)
    }

    private fun showCloseTarget() {
        if (closeTarget != null) {
            closeTarget?.visibility = View.VISIBLE
            return
        }
        val size = dp(64)
        val frame = FrameLayout(this).apply {
            background = ContextCompat.getDrawable(this@TranslateService, R.drawable.close_bg)
            addView(ImageView(this@TranslateService).apply {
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
    }

    private fun overClose(): Boolean {
        val bx = bubbleParams.x + bubbleSize / 2f
        val by = bubbleParams.y + bubbleSize / 2f
        val cx = screenW / 2f
        val cy = screenH - dp(88).toFloat()
        return hypot(bx - cx, by - cy) < dp(80)
    }
}
