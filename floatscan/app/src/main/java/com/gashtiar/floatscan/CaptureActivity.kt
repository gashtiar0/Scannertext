package com.gashtiar.floatscan

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Opened by the floating bubble: camera → OCR / barcode → clipboard. */
class CaptureActivity : AppCompatActivity() {

    private lateinit var preview: PreviewView
    private lateinit var overlay: FrameOverlayView
    private lateinit var busy: View
    private lateinit var panel: View
    private lateinit var panelTitle: TextView
    private lateinit var resultText: EditText
    private lateinit var hint: View
    private lateinit var shutter: ImageButton
    private lateinit var langChips: Map<String, TextView>

    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var torch = false
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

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
        setContentView(R.layout.activity_capture)

        preview = findViewById(R.id.preview)
        overlay = findViewById(R.id.overlay)
        busy = findViewById(R.id.busy)
        panel = findViewById(R.id.panel)
        panelTitle = findViewById(R.id.panelTitle)
        resultText = findViewById(R.id.resultText)
        hint = findViewById(R.id.hint)
        shutter = findViewById(R.id.btnShutter)

        findViewById<ImageButton>(R.id.btnClose).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnFlash).setOnClickListener {
            torch = !torch
            camera?.cameraControl?.enableTorch(torch)
            it.alpha = if (torch) 1f else 0.7f
        }
        shutter.setOnClickListener { capture() }
        findViewById<View>(R.id.btnDone).setOnClickListener {
            copy(resultText.text.toString())
            finish()
        }
        findViewById<View>(R.id.btnRetake).setOnClickListener { showPanel(false) }

        langChips = mapOf(
            "ckb" to findViewById(R.id.langCkb),
            "ckb+eng" to findViewById(R.id.langMix),
            "eng" to findViewById(R.id.langEng),
        )
        langChips.forEach { (lang, chip) ->
            chip.setOnClickListener {
                Prefs.setLang(this, lang)
                updateChips()
            }
        }
        updateChips()

        overlay.onTap = { x, y ->
            val cam = camera
            if (cam != null) {
                val point = preview.meteringPointFactory.createPoint(x, y)
                cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
            }
        }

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
        BubbleService.send(this, BubbleService.ACTION_HIDE)
    }

    override fun onPause() {
        super.onPause()
        BubbleService.send(this, BubbleService.ACTION_SHOW)
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun updateChips() {
        val cur = Prefs.lang(this)
        langChips.forEach { (lang, chip) -> chip.isSelected = lang == cur }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val ic = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val groupBuilder = UseCaseGroup.Builder().addUseCase(pv).addUseCase(ic)
                preview.viewPort?.let { groupBuilder.setViewPort(it) }
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, groupBuilder.build()
                )
                imageCapture = ic
            } catch (e: Exception) {
                Toast.makeText(this, "کامێرا نەکرایەوە: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capture() {
        val ic = imageCapture ?: return
        shutter.isEnabled = false
        busy.visibility = View.VISIBLE
        val frac = overlay.frameFraction()
        val lang = Prefs.lang(this)
        ic.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val result = try {
                    val bmp = toCroppedBitmap(image, frac)
                    image.close()
                    Ocr.scan(applicationContext, bmp, lang)
                } catch (e: Throwable) {
                    runCatching { image.close() }
                    runOnUiThread { fail("هەڵە: ${e.message}") }
                    return
                }
                runOnUiThread { done(result) }
            }

            override fun onError(exception: ImageCaptureException) {
                runOnUiThread { fail("وێنە نەگیرا: ${exception.message}") }
            }
        })
    }

    /** Applies the viewport crop + rotation, then crops to the on-screen frame. */
    private fun toCroppedBitmap(image: ImageProxy, frac: android.graphics.RectF): Bitmap {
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

    private fun fail(msg: String) {
        busy.visibility = View.GONE
        shutter.isEnabled = true
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun done(r: ScanResult) {
        busy.visibility = View.GONE
        shutter.isEnabled = true
        if (r.text.isBlank()) {
            Toast.makeText(this, "هیچ نووسینێک نەدۆزرایەوە، نزیکتر و ڕوونتر بیگرە", Toast.LENGTH_LONG).show()
            return
        }
        copy(r.text)
        vibrate()
        panelTitle.text = if (r.isBarcode) "✓ بارکۆد خوێندرایەوە و کۆپی کرا" else "✓ نووسینەکە کۆپی کرا"
        resultText.setText(r.text)
        showPanel(true)
    }

    private fun showPanel(show: Boolean) {
        panel.visibility = if (show) View.VISIBLE else View.GONE
        hint.visibility = if (show) View.INVISIBLE else View.VISIBLE
        shutter.visibility = if (show) View.INVISIBLE else View.VISIBLE
        if (show) {
            panel.translationY = 400f
            panel.animate().translationY(0f).setDuration(250).start()
        } else {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(resultText.windowToken, 0)
        }
    }

    private fun copy(text: String) {
        if (text.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("FloatScan", text))
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "کۆپی کرا ✓", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(40)
        }
    }
}
