package com.gashtiar.sadascan

import android.Manifest
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** Camera screen. Auto mode scans whatever appears in the frame; manual mode only scans on the shutter. */
class ScanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_AUTO = "auto"
        private const val LANG = "ckb+eng"
        val FRAME = RectF(0.06f, 0.20f, 0.94f, 0.50f)

        fun open(c: Context, auto: Boolean) {
            val i = Intent(c, ScanActivity::class.java)
                .putExtra(EXTRA_AUTO, auto)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            try {
                c.startActivity(i)
            } catch (e: Exception) {
                runCatching {
                    PendingIntent.getActivity(c, if (auto) 11 else 12, i,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE).send()
                }
            }
        }
    }

    private lateinit var preview: PreviewView
    private lateinit var frameView: FrameView
    private lateinit var modeLabel: TextView
    private lateinit var chipAuto: TextView
    private lateinit var chipManual: TextView
    private lateinit var shutter: TextView
    private lateinit var resultText: TextView
    private lateinit var resultCard: LinearLayout
    private lateinit var counter: TextView
    private lateinit var busy: TextView

    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var engine: OcrEngine
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var torch = false
    private var tone: ToneGenerator? = null
    private val results = mutableListOf<String>()

    @Volatile private var auto = true
    @Volatile private var paused = false
    private var lastCode: String? = null
    private var lastCodeSeen = 0L
    private var lastText = ""
    private var lastOcr = 0L

    private val camPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) preview.post { startCamera() } else {
            Toast.makeText(this, "پێویستە ڕێگە بە کامێرا بدەیت", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = OcrEngine(applicationContext)
        tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull()
        buildUi()
        setMode(intent.getBooleanExtra(EXTRA_AUTO, true))
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            preview.post { startCamera() }
        } else camPermission.launch(Manifest.permission.CAMERA)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setMode(intent.getBooleanExtra(EXTRA_AUTO, auto))
    }

    override fun onResume() { super.onResume(); paused = false; BubbleService.send(this, BubbleService.ACTION_HIDE) }
    override fun onPause() { super.onPause(); paused = true; BubbleService.send(this, BubbleService.ACTION_SHOW) }

    override fun onDestroy() {
        paused = true
        tone?.release()
        worker.execute { engine.close() }
        worker.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ UI

    private fun chip(label: String) = TextView(this).apply {
        text = label
        textSize = 16f
        gravity = Gravity.CENTER
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        minHeight = dp(48)
        setPadding(dp(10), dp(10), dp(10), dp(10))
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        frameView = FrameView(this)
        root.addView(frameView, FrameLayout.LayoutParams(-1, -1))

        // top bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(8))
        }
        fun roundBtn(t: String, onClick: () -> Unit) = TextView(this).apply {
            text = t; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = Ui.circle(0x88000000.toInt(), this@ScanActivity)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        top.addView(roundBtn("✕") { finish() })
        modeLabel = TextView(this).apply {
            textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        top.addView(modeLabel, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(roundBtn("🔦") {
            torch = !torch
            camera?.cameraControl?.enableTorch(torch)
        })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        busy = TextView(this).apply {
            text = "⏳ سکان دەکرێت…"; textSize = 16f; setTextColor(Color.WHITE)
            background = Ui.round(0xCC000000.toInt(), 14, this@ScanActivity)
            setPadding(dp(18), dp(10), dp(18), dp(10)); visibility = View.GONE
        }
        root.addView(busy, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // bottom panel
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(18))
            background = Ui.round(0xE60B0F14.toInt(), 26, this@ScanActivity)
        }
        resultCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(Ui.CARD, 16, this@ScanActivity)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        resultText = TextView(this).apply {
            textSize = 16f; setTextColor(Ui.TEXT); setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        resultCard.addView(ScrollView(this).apply { addView(resultText) }, LinearLayout.LayoutParams(-1, dp(96)))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        fun small(t: String, onClick: () -> Unit) = chip(t).apply {
            setTextColor(Ui.TEXT); textSize = 14f
            background = Ui.round(0xFF232A33.toInt(), 12, this@ScanActivity)
            setOnClickListener { onClick() }
        }
        actions.addView(small("📋 کۆپی") {
            copy(resultText.text.toString()); toast("کۆپی کرا ✓")
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        actions.addView(small("↗ ناردن") { share(resultText.text.toString()) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        actions.addView(small("📚 هەمووی") {
            if (results.isNotEmpty()) { copy(results.joinToString("\n")); toast("هەموو ${results.size} دانەکە کۆپی کران ✓") }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        resultCard.addView(actions)
        counter = TextView(this).apply { textSize = 13f; setTextColor(Ui.MUTED); setPadding(0, dp(6), 0, 0) }
        resultCard.addView(counter)
        bottom.addView(resultCard, LinearLayout.LayoutParams(-1, -2))

        shutter = TextView(this).apply {
            text = "◉  سکان بکە"
            textSize = 19f; setTextColor(0xFF0B0F14.toInt()); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = Ui.round(Color.WHITE, 30, this@ScanActivity)
            setOnClickListener { manualCapture() }
        }
        bottom.addView(shutter, LinearLayout.LayoutParams(-1, dp(62)).apply { topMargin = dp(10) })

        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.round(0xFF161B22.toInt(), 26, this@ScanActivity)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        chipAuto = chip("⚡ خۆکار").apply { setOnClickListener { setMode(true) } }
        chipManual = chip("◉ دەستی").apply { setOnClickListener { setMode(false) } }
        modes.addView(chipAuto, LinearLayout.LayoutParams(0, -2, 1f))
        modes.addView(chipManual, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(modes, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(8); rightMargin = dp(8); bottomMargin = dp(8)
        })
        setContentView(root)
    }

    private fun setMode(a: Boolean) {
        auto = a
        lastText = ""; lastCode = null
        modeLabel.text = if (a) "⚡ سکانی خۆکار" else "◉ سکانی دەستی"
        shutter.visibility = if (a) View.GONE else View.VISIBLE
        chipAuto.background = if (a) Ui.round(Ui.GREEN, 22, this) else null
        chipAuto.setTextColor(if (a) 0xFF06210F.toInt() else Ui.MUTED)
        chipManual.background = if (!a) Ui.round(Color.WHITE, 22, this) else null
        chipManual.setTextColor(if (!a) 0xFF0B0F14.toInt() else Ui.MUTED)
        frameView.color = if (a) Ui.GREEN else Color.WHITE
        frameView.invalidate()
    }

    // ------------------------------------------------------------------ camera

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    ).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(worker) { analyze(it) }
                val group = UseCaseGroup.Builder().addUseCase(pv).addUseCase(ic).addUseCase(analysis)
                preview.viewPort?.let { group.setViewPort(it) }
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group.build())
                imageCapture = ic
            } catch (e: Exception) {
                toast("کامێرا نەکرایەوە: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Auto mode only: every frame, barcode first, then text (about once a second). */
    private fun analyze(image: ImageProxy) {
        try {
            if (paused || !auto) return
            val now = SystemClock.elapsedRealtime()
            val bmp = crop(image, FRAME)
            val code = engine.barcode(bmp)
            if (code != null) {
                val repeat = code == lastCode && now - lastCodeSeen < 1500
                lastCodeSeen = now
                if (!repeat) { lastCode = code; runOnUiThread { found(code, true) } }
                return
            }
            if (now - lastOcr > 900) {
                val (text, conf) = engine.text(bmp, LANG)
                lastOcr = SystemClock.elapsedRealtime()
                val norm = text.replace(Regex("\\s+"), " ").trim()
                if (conf >= 62 && norm.count { it.isLetterOrDigit() } >= 3 && !similar(norm, lastText)) {
                    lastText = norm
                    runOnUiThread { found(text, false) }
                }
            }
        } catch (_: Throwable) {
        } finally {
            image.close()
        }
    }

    private fun manualCapture() {
        val ic = imageCapture ?: return
        paused = true
        busy.visibility = View.VISIBLE
        ic.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val r = try {
                    val bmp = crop(image, FRAME)
                    image.close()
                    Ocr.scan(applicationContext, bmp, LANG)
                } catch (e: Throwable) {
                    runCatching { image.close() }
                    runOnUiThread { endManual(); toast("هەڵە: ${e.message}") }
                    return
                }
                runOnUiThread {
                    endManual()
                    if (r.text.isBlank()) toast("هیچ شتێک نەدۆزرایەوە، نزیکتر بیگرە")
                    else found(r.text, r.isBarcode)
                }
            }
            override fun onError(exception: ImageCaptureException) {
                runOnUiThread { endManual(); toast("وێنە نەگیرا: ${exception.message}") }
            }
        })
    }

    private fun endManual() { busy.visibility = View.GONE; paused = false }

    private fun crop(image: ImageProxy, frac: RectF): Bitmap {
        val full = image.toBitmap()
        val cr: Rect = image.cropRect
        val left = cr.left.coerceIn(0, full.width - 1)
        val top = cr.top.coerceIn(0, full.height - 1)
        val w = cr.width().coerceIn(1, full.width - left)
        val h = cr.height().coerceIn(1, full.height - top)
        var bmp = Bitmap.createBitmap(full, left, top, w, h)
        val rot = image.imageInfo.rotationDegrees
        if (rot != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
        val x = (frac.left * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (frac.top * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val cw = ((frac.right - frac.left) * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val ch = ((frac.bottom - frac.top) * bmp.height).toInt().coerceIn(1, bmp.height - y)
        return Bitmap.createBitmap(bmp, x, y, cw, ch)
    }

    private fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val x = a.take(160); val y = b.take(160)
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
        return prev[y.length].toFloat() / max(x.length, y.length) < 0.25f
    }

    // ------------------------------------------------------------------ results

    private fun found(text: String, isBarcode: Boolean) {
        if (isFinishing) return
        results.add(0, text)
        copy(text)
        runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }
        vibrate()
        resultCard.visibility = View.VISIBLE
        resultText.text = text
        counter.text = (if (isBarcode) "▦ بارکۆد" else "✎ نووسین") + " · کۆپی کرا ✓ · کۆی سکانەکان: ${results.size}"
        frameView.flash()
    }

    private fun copy(t: String) {
        if (t.isBlank()) return
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("SadaScan", t))
    }

    private fun share(t: String) {
        if (t.isBlank()) return
        runCatching {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "ناردن"))
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
        else v.vibrate(35)
    }

    /** Darkens everything outside the scan frame and draws its corners. */
    class FrameView(c: Context) : View(c) {
        var color = Color.WHITE
        private var flashUntil = 0L
        private val dim = Paint().apply { this.color = 0x88000000.toInt() }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 5 * c.resources.displayMetrics.density; strokeCap = Paint.Cap.ROUND
        }
        private val fill = Paint().apply { style = Paint.Style.FILL }

        fun flash() { flashUntil = SystemClock.elapsedRealtime() + 250; invalidate(); postDelayed({ invalidate() }, 260) }

        override fun onDraw(canvas: Canvas) {
            val r = RectF(FRAME.left * width, FRAME.top * height, FRAME.right * width, FRAME.bottom * height)
            val rad = 18 * resources.displayMetrics.density
            val hole = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                addRoundRect(r, rad, rad, Path.Direction.CW)
            }
            canvas.drawPath(hole, dim)
            if (SystemClock.elapsedRealtime() < flashUntil) {
                fill.color = (color and 0x00FFFFFF) or 0x44000000
                canvas.drawRoundRect(r, rad, rad, fill)
            }
            line.color = color
            val L = 36 * resources.displayMetrics.density
            canvas.drawLine(r.left, r.top + L, r.left, r.top, line); canvas.drawLine(r.left, r.top, r.left + L, r.top, line)
            canvas.drawLine(r.right - L, r.top, r.right, r.top, line); canvas.drawLine(r.right, r.top, r.right, r.top + L, line)
            canvas.drawLine(r.left, r.bottom - L, r.left, r.bottom, line); canvas.drawLine(r.left, r.bottom, r.left + L, r.bottom, line)
            canvas.drawLine(r.right - L, r.bottom, r.right, r.bottom, line); canvas.drawLine(r.right, r.bottom - L, r.right, r.bottom, line)
        }
    }
}
