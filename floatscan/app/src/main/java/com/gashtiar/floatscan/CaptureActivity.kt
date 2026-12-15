package com.gashtiar.floatscan

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Opened by the floating bubble. Scans AUTOMATICALLY, like a cashier scanner:
 * every barcode / piece of text that appears in the frame is beeped, copied
 * to the clipboard and added to the list. The shutter button still does a
 * manual full-resolution scan.
 */
class CaptureActivity : AppCompatActivity() {

    private lateinit var preview: PreviewView
    private lateinit var overlay: FrameOverlayView
    private lateinit var busy: View
    private lateinit var counter: TextView
    private lateinit var status: TextView
    private lateinit var itemsScroll: ScrollView
    private lateinit var items: LinearLayout
    private lateinit var langRow: View
    private lateinit var btnSound: ImageButton
    private lateinit var langChips: Map<String, TextView>
    private lateinit var modeChips: Map<String, TextView>

    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var torch = false
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private lateinit var engine: OcrEngine
    private var tone: ToneGenerator? = null

    private val results = mutableListOf<String>()

    // read on the analysis thread
    @Volatile private var frameFrac = RectF(0.06f, 0.24f, 0.94f, 0.56f)
    @Volatile private var mode = "both"
    @Volatile private var lang = "ckb"
    @Volatile private var analysisPaused = false
    private var lastCode: String? = null
    private var lastCodeSeen = 0L
    private var lastText = ""
    private var lastOcr = 0L

    private val camPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) preview.post { startCamera() }
            else {
                Toast.makeText(this, "پێویستە ڕێگە بە کامێرا بدەیت", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BubbleService.openedAt = System.currentTimeMillis()
        setContentView(R.layout.activity_capture)
        engine = OcrEngine(applicationContext)

        preview = findViewById(R.id.preview)
        overlay = findViewById(R.id.overlay)
        busy = findViewById(R.id.busy)
        counter = findViewById(R.id.counter)
        status = findViewById(R.id.status)
        itemsScroll = findViewById(R.id.itemsScroll)
        items = findViewById(R.id.items)
        langRow = findViewById(R.id.langRow)
        btnSound = findViewById(R.id.btnSound)

        mode = Prefs.mode(this)
        lang = Prefs.lang(this)

        findViewById<ImageButton>(R.id.btnClose).setOnClickListener { finish() }
        findViewById<View>(R.id.btnDone).setOnClickListener { finish() }
        findViewById<View>(R.id.btnCopyAll).setOnClickListener {
            if (results.isEmpty()) return@setOnClickListener
            copy(results.joinToString("\n"))
            Toast.makeText(this, "هەموو ${results.size} دانەکە کۆپی کران ✓", Toast.LENGTH_SHORT).show()
        }
        findViewById<ImageButton>(R.id.btnFlash).setOnClickListener {
            torch = !torch
            camera?.cameraControl?.enableTorch(torch)
            it.alpha = if (torch) 1f else 0.7f
        }
        btnSound.setOnClickListener {
            Prefs.setSound(this, !Prefs.sound(this))
            updateSoundIcon()
            if (Prefs.sound(this)) beep()
        }
        updateSoundIcon()
        findViewById<ImageButton>(R.id.btnShutter).setOnClickListener { manualCapture() }

        langChips = mapOf(
            "ckb" to findViewById(R.id.langCkb),
            "ckb+eng" to findViewById(R.id.langMix),
            "eng" to findViewById(R.id.langEng),
        )
        langChips.forEach { (l, chip) ->
            chip.setOnClickListener {
                Prefs.setLang(this, l)
                lang = l
                lastText = ""
                updateChips()
            }
        }
        modeChips = mapOf(
            "both" to findViewById(R.id.modeBoth),
            "barcode" to findViewById(R.id.modeBarcode),
            "text" to findViewById(R.id.modeText),
        )
        modeChips.forEach { (m, chip) ->
            chip.setOnClickListener {
                Prefs.setMode(this, m)
                mode = m
                updateChips()
            }
        }
        updateChips()

        overlay.onTap = { x, y ->
            camera?.cameraControl?.startFocusAndMetering(
                FocusMeteringAction.Builder(preview.meteringPointFactory.createPoint(x, y)).build()
            )
        }
        // keep a thread-safe copy of the frame for the analyzer
        overlay.viewTreeObserver.addOnDrawListener { frameFrac = overlay.frameFraction() }

        tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            preview.post { startCamera() }
        } else {
            camPermission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        analysisPaused = false
        BubbleService.send(this, BubbleService.ACTION_HIDE)
    }

    override fun onPause() {
        super.onPause()
        analysisPaused = true
        BubbleService.send(this, BubbleService.ACTION_SHOW)
    }

    override fun onDestroy() {
        analysisPaused = true
        tone?.release()
        worker.execute { engine.close() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun updateChips() {
        langChips.forEach { (l, chip) -> chip.isSelected = l == lang }
        modeChips.forEach { (m, chip) -> chip.isSelected = m == mode }
        langRow.visibility = if (mode == "barcode") View.INVISIBLE else View.VISIBLE
    }

    private fun updateSoundIcon() {
        btnSound.setImageResource(if (Prefs.sound(this)) R.drawable.ic_sound else R.drawable.ic_mute)
    }

    // ------------------------------------------------------------------ camera

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val ic = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder().setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        ).build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(worker) { image -> analyze(image) }

                val group = UseCaseGroup.Builder().addUseCase(pv).addUseCase(ic).addUseCase(analysis)
                preview.viewPort?.let { group.setViewPort(it) }
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group.build())
                imageCapture = ic
            } catch (e: Exception) {
                Toast.makeText(this, "کامێرا نەکرایەوە: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Runs on [worker] for every camera frame (latest only). */
    private fun analyze(image: ImageProxy) {
        try {
            if (analysisPaused) return
            val now = SystemClock.elapsedRealtime()
            val m = mode
            val bmp = toCroppedBitmap(image, frameFrac)

            if (m != "text") {
                val code = engine.barcode(bmp)
                if (code != null) {
                    // same code still in view → don't beep again until it has left for 1.5 s
                    val repeat = code == lastCode && now - lastCodeSeen < 1500
                    lastCodeSeen = now
                    if (!repeat) {
                        lastCode = code
                        runOnUiThread { onFound(code, true) }
                    }
                    return
                }
            }

            if (m != "barcode" && now - lastOcr > 900) {
                val (text, conf) = engine.text(bmp, lang)
                lastOcr = SystemClock.elapsedRealtime()
                val norm = text.replace(Regex("\\s+"), " ").trim()
                val letters = norm.count { it.isLetterOrDigit() }
                if (conf >= 62 && letters >= 3 && !similar(norm, lastText)) {
                    lastText = norm
                    runOnUiThread { onFound(text, false) }
                }
            }
        } catch (_: Throwable) {
        } finally {
            image.close()
        }
    }

    /** True when two strings are (almost) the same — avoids re-beeping still text. */
    private fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val x = a.take(160)
        val y = b.take(160)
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
        val dist = prev[y.length]
        return dist.toFloat() / max(x.length, y.length) < 0.25f
    }

    private fun manualCapture() {
        val ic = imageCapture ?: return
        analysisPaused = true
        busy.visibility = View.VISIBLE
        val frac = overlay.frameFraction()
        val l = lang
        ic.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val r = try {
                    val bmp = toCroppedBitmap(image, frac)
                    image.close()
                    Ocr.scan(applicationContext, bmp, l)
                } catch (e: Throwable) {
                    runCatching { image.close() }
                    runOnUiThread { endManual("هەڵە: ${e.message}") }
                    return
                }
                runOnUiThread {
                    endManual(null)
                    if (r.text.isBlank()) {
                        Toast.makeText(this@CaptureActivity, "هیچ نووسینێک نەدۆزرایەوە", Toast.LENGTH_SHORT).show()
                    } else {
                        lastText = r.text.replace(Regex("\\s+"), " ").trim()
                        onFound(r.text, r.isBarcode)
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                runOnUiThread { endManual("وێنە نەگیرا: ${exception.message}") }
            }
        })
    }

    private fun endManual(error: String?) {
        busy.visibility = View.GONE
        analysisPaused = false
        if (error != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show()
    }

    /** Applies the viewport crop + rotation, then crops to the on-screen frame. */
    private fun toCroppedBitmap(image: ImageProxy, frac: RectF): Bitmap {
        val full = image.toBitmap()
        val cr: Rect = image.cropRect
        val left = cr.left.coerceIn(0, full.width - 1)
        val top = cr.top.coerceIn(0, full.height - 1)
        val w = cr.width().coerceIn(1, full.width - left)
        val h = cr.height().coerceIn(1, full.height - top)
        var bmp = Bitmap.createBitmap(full, left, top, w, h)
        val rot = image.imageInfo.rotationDegrees
        if (rot != 0) {
            val m = Matrix().apply { postRotate(rot.toFloat()) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val x = (frac.left * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (frac.top * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val cw = ((frac.right - frac.left) * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val ch = ((frac.bottom - frac.top) * bmp.height).toInt().coerceIn(1, bmp.height - y)
        return Bitmap.createBitmap(bmp, x, y, cw, ch)
    }

    // ------------------------------------------------------------------ results

    private fun onFound(text: String, isBarcode: Boolean) {
        if (isFinishing) return
        results.add(0, text)
        copy(text)
        beep()
        vibrate()
        overlay.pulse()
        addItemView(text, isBarcode)
        counter.text = "✓ ${results.size} دانە سکان کرا · دوایین دانە کۆپی کرا"
        status.text = if (isBarcode) "▦ بارکۆد" else "✓ نووسین"
        status.postDelayed({ status.text = "⚡ سکانی خۆکار" }, 1200)
    }

    private fun addItemView(text: String, isBarcode: Boolean) {
        val d = resources.displayMetrics.density
        val tv = TextView(this).apply {
            this.text = (if (isBarcode) "▦  " else "✎  ") + text.replace('\n', ' ')
            setTextColor(0xFFEFF2FF.toInt())
            textSize = 14.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.item_bg)
            val p = (12 * d).toInt()
            setPadding(p, p, p, p)
            setOnClickListener {
                copy(text)
                Toast.makeText(this@CaptureActivity, "کۆپی کرا ✓", Toast.LENGTH_SHORT).show()
            }
            setOnLongClickListener {
                results.remove(text)
                items.removeView(this)
                resizeList()
                true
            }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = (6 * d).toInt() }
        items.addView(tv, 0, lp)
        tv.alpha = 0f
        tv.animate().alpha(1f).setDuration(200).start()
        resizeList()
        itemsScroll.post { itemsScroll.scrollTo(0, 0) }
    }

    private fun resizeList() {
        val d = resources.displayMetrics.density
        val n = items.childCount
        itemsScroll.visibility = if (n == 0) View.GONE else View.VISIBLE
        val lp = itemsScroll.layoutParams
        lp.height = (min(n, 3) * 58 * d).toInt()
        itemsScroll.layoutParams = lp
    }

    private fun copy(text: String) {
        if (text.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("FloatScan", text))
    }

    private fun beep() {
        if (!Prefs.sound(this)) return
        runCatching { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(35)
        }
    }
}
