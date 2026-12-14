package com.gashtiar.subtrans

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Scripts {
    /** ML Kit recognisers that "auto" cycles through (each also reads Latin). */
    val autoCycle = listOf("latin", "japanese", "chinese", "korean", "devanagari")

    fun isCjk(ocr: String) = ocr == "chinese" || ocr == "japanese" || ocr == "tess:tha" ||
        ocr == "tess:khm" || ocr == "tess:lao" || ocr == "tess:mya"
}

/**
 * OCR for many scripts. ML Kit for Latin/CJK/Devanagari, Tesseract for
 * Arabic, Persian and Cyrillic. Use from ONE background thread.
 */
class ScriptOcr(private val context: Context) {
    private val ml = HashMap<String, TextRecognizer>()
    private var tess: TessBaseAPI? = null
    private var tessLang: String? = null

    private fun mlClient(script: String): TextRecognizer = ml.getOrPut(script) {
        TextRecognition.getClient(
            when (script) {
                "chinese" -> ChineseTextRecognizerOptions.Builder().build()
                "japanese" -> JapaneseTextRecognizerOptions.Builder().build()
                "korean" -> KoreanTextRecognizerOptions.Builder().build()
                "devanagari" -> DevanagariTextRecognizerOptions.Builder().build()
                else -> TextRecognizerOptions.DEFAULT_OPTIONS
            }
        )
    }

    /** Returns the text lines found, top to bottom. */
    /** Called (on the worker thread) when a language model must be downloaded first. */
    var onDownload: ((String) -> Unit)? = null

    /** A recognised line and its box in the bitmap (null for Tesseract). */
    data class Line(val text: String, val box: Rect?)

    fun lines(bmp: Bitmap, script: String): List<Line> = when {
        script.startsWith("tess:") -> tesseract(bmp, script.removePrefix("tess:")).map { Line(it, null) }
        else -> {
            val r = Tasks.await(mlClient(script).process(InputImage.fromBitmap(bmp, 0)))
            r.textBlocks.flatMap { it.lines }
                .sortedBy { it.boundingBox?.top ?: 0 }
                .map { Line(it.text.trim(), it.boundingBox) }
        }
    }

    /**
     * Makes sure tessdata/<lang>.traineddata exists: copied from the APK if
     * bundled, otherwise downloaded once from the official tessdata_fast repo.
     */
    private val failed = HashMap<String, Long>()

    private fun ensureModel(lang: String): String? {
        val base = File(context.filesDir, "tesseract")
        val dir = File(base, "tessdata").also { it.mkdirs() }
        val out = File(dir, "$lang.traineddata")
        if (out.exists() && out.length() > 0L) return base.absolutePath
        val failedAt = failed[lang]
        if (failedAt != null && System.currentTimeMillis() - failedAt < 20000) return null
        val bundled = context.assets.list("tessdata")?.contains("$lang.traineddata") == true
        return try {
            if (bundled) {
                context.assets.open("tessdata/$lang.traineddata").use { i -> out.outputStream().use { i.copyTo(it) } }
            } else {
                onDownload?.invoke(lang)
                val tmp = File(dir, "$lang.part")
                val conn = (URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/$lang.traineddata")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 30000
                }
                conn.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                conn.disconnect()
                if (!tmp.renameTo(out)) return null
            }
            base.absolutePath
        } catch (e: Exception) {
            out.delete()
            failed[lang] = System.currentTimeMillis()
            null
        }
    }

    private fun tesseract(src: Bitmap, lang: String): List<String> {
        var t = tess
        if (t == null || tessLang != lang) {
            t?.recycle()
            tess = null
            tessLang = null
            val dataPath = ensureModel(lang) ?: throw IllegalStateException("model $lang unavailable")
            t = TessBaseAPI()
            if (!t.init(dataPath, lang, TessBaseAPI.OEM_LSTM_ONLY)) {
                t.recycle()
                tess = null
                return emptyList()
            }
            t.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            tess = t
            tessLang = lang
        }
        val img = prepare(src)
        t.setImage(img)
        val text = t.getUTF8Text() ?: ""
        val conf = t.meanConfidence()
        t.clear()
        img.recycle()
        if (conf < 55) return emptyList()
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** Grayscale + upscale: screen captures are small, Tesseract likes big text. */
    private fun prepare(src: Bitmap): Bitmap {
        val scale = if (src.width < 1400) 2f else 1f
        val out = Bitmap.createBitmap(
            (src.width * scale).toInt(), (src.height * scale).toInt(), Bitmap.Config.ARGB_8888
        )
        val c = Canvas(out)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        c.scale(scale, scale)
        c.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    fun close() {
        ml.values.forEach { runCatching { it.close() } }
        ml.clear()
        tess?.recycle()
        tess = null
    }
}
