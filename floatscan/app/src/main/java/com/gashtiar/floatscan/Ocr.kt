package com.gashtiar.floatscan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/** Result of a scan: either a barcode/QR value or recognised text. */
data class ScanResult(val text: String, val isBarcode: Boolean)

object Ocr {
    private const val DATA_VERSION = 1

    /** Copies bundled traineddata from assets to private storage (once). */
    fun ensureData(context: Context): String {
        val base = File(context.filesDir, "tesseract")
        val tessdata = File(base, "tessdata")
        tessdata.mkdirs()
        val marker = File(base, "version")
        val upToDate = marker.exists() && marker.readText().trim() == DATA_VERSION.toString()
        for (name in context.assets.list("tessdata") ?: emptyArray()) {
            val out = File(tessdata, name)
            if (!upToDate || !out.exists() || out.length() == 0L) {
                context.assets.open("tessdata/$name").use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            }
        }
        if (!upToDate) marker.writeText(DATA_VERSION.toString())
        return base.absolutePath
    }

    /** Grayscale + mild contrast, and upscale small crops: helps Tesseract a lot. */
    fun prepare(src: Bitmap): Bitmap {
        val scale = when {
            src.width < 700 -> 2.5f
            src.width < 1200 -> 1.6f
            else -> 1f
        }
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.25f
        val t = (-0.5f * contrast + 0.5f) * 255f
        cm.postConcat(ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, t,
            0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.scale(scale, scale)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun tryBarcode(bmp: Bitmap): String? {
        return try {
            val client = BarcodeScanning.getClient()
            val list = Tasks.await(client.process(InputImage.fromBitmap(bmp, 0)))
            client.close()
            list.firstOrNull { !it.rawValue.isNullOrEmpty() }?.rawValue
        } catch (e: Exception) {
            null
        }
    }

    fun clean(s: String): String =
        s.replace("\r", "")
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    /** Runs on a background thread. */
    fun scan(context: Context, bmp: Bitmap, lang: String): ScanResult {
        tryBarcode(bmp)?.let { return ScanResult(it, true) }

        val dataPath = ensureData(context)
        val tess = TessBaseAPI()
        try {
            if (!tess.init(dataPath, lang, TessBaseAPI.OEM_LSTM_ONLY)) {
                throw IllegalStateException("Tesseract init failed ($lang)")
            }
            tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            tess.setVariable("preserve_interword_spaces", "1")
            val prepared = prepare(bmp)
            tess.setImage(prepared)
            val text = tess.getUTF8Text() ?: ""
            prepared.recycle()
            return ScanResult(clean(text), false)
        } finally {
            tess.recycle()
        }
    }
}

/**
 * Keeps a Tesseract instance and a barcode client alive between frames, so
 * continuous (automatic) scanning is fast. Use from ONE background thread.
 */
class OcrEngine(private val context: Context) {
    private var tess: TessBaseAPI? = null
    private var tessLang: String? = null
    private val barcodeClient = BarcodeScanning.getClient()

    fun barcode(bmp: Bitmap): String? = try {
        Tasks.await(barcodeClient.process(InputImage.fromBitmap(bmp, 0)))
            .firstOrNull { !it.rawValue.isNullOrEmpty() }?.rawValue
    } catch (e: Exception) {
        null
    }

    /** Returns recognised text and Tesseract mean confidence (0..100). */
    fun text(bmp: Bitmap, lang: String): Pair<String, Int> {
        var t = tess
        if (t == null || tessLang != lang) {
            t?.recycle()
            t = TessBaseAPI()
            if (!t.init(Ocr.ensureData(context), lang, TessBaseAPI.OEM_LSTM_ONLY)) {
                t.recycle()
                tess = null
                throw IllegalStateException("Tesseract init failed ($lang)")
            }
            t.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            t.setVariable("preserve_interword_spaces", "1")
            tess = t
            tessLang = lang
        }
        val prepared = Ocr.prepare(bmp)
        t.setImage(prepared)
        val text = t.getUTF8Text() ?: ""
        val conf = t.meanConfidence()
        t.clear()
        prepared.recycle()
        return Ocr.clean(text) to conf
    }

    fun close() {
        tess?.recycle()
        tess = null
        runCatching { barcodeClient.close() }
    }
}
