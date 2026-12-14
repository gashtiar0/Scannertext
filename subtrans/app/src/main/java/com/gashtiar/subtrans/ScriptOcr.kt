package com.gashtiar.subtrans

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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

/** Caption scripts the user can choose from. */
object Scripts {
    const val AUTO = "auto"
    val ids = listOf("auto", "latin", "arabic", "persian", "cyrillic", "chinese", "japanese", "korean", "devanagari")
    val labels = listOf(
        "خۆکار (ئینگلیزی، تورکی، چینی، ژاپۆنی، کۆری، هیندی...)",
        "ئینگلیزی / تورکی / ئەوروپی (لاتینی)",
        "عەرەبی",
        "فارسی",
        "ڕووسی / ئۆکراینی (سریلی)",
        "چینی",
        "ژاپۆنی",
        "کۆری",
        "هیندی",
    )
    fun label(id: String) = labels.getOrElse(ids.indexOf(id).coerceAtLeast(0)) { labels[0] }

    /** Scripts that "auto" cycles through (all ML Kit; each also reads Latin except Devanagari). */
    val autoCycle = listOf("latin", "japanese", "chinese", "korean", "devanagari")

    fun isCjk(id: String) = id == "chinese" || id == "japanese"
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
    fun lines(bmp: Bitmap, script: String): List<String> = when (script) {
        "arabic" -> tesseract(bmp, "ara")
        "persian" -> tesseract(bmp, "fas")
        "cyrillic" -> tesseract(bmp, "rus")
        else -> {
            val r = Tasks.await(mlClient(script).process(InputImage.fromBitmap(bmp, 0)))
            r.textBlocks.flatMap { it.lines }
                .sortedBy { it.boundingBox?.top ?: 0 }
                .map { it.text.trim() }
        }
    }

    private fun ensureData(): String {
        val base = File(context.filesDir, "tesseract")
        val dir = File(base, "tessdata").also { it.mkdirs() }
        for (name in context.assets.list("tessdata") ?: emptyArray()) {
            val out = File(dir, name)
            if (!out.exists() || out.length() == 0L) {
                context.assets.open("tessdata/$name").use { i -> out.outputStream().use { i.copyTo(it) } }
            }
        }
        return base.absolutePath
    }

    private fun tesseract(src: Bitmap, lang: String): List<String> {
        var t = tess
        if (t == null || tessLang != lang) {
            t?.recycle()
            t = TessBaseAPI()
            if (!t.init(ensureData(), lang, TessBaseAPI.OEM_LSTM_ONLY)) {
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
