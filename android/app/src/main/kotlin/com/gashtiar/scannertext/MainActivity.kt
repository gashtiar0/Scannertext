package com.gashtiar.scannertext

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import com.googlecode.tesseract.android.TessBaseAPI
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.util.concurrent.Executors

/**
 * Hosts a small platform channel that runs Tesseract OCR (used for Kurdish
 * Sorani / Arabic script, which Google ML Kit does not support).
 */
class MainActivity : FlutterActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "smart_scanner/tesseract")
            .setMethodCallHandler { call, result ->
                if (call.method != "recognize") {
                    result.notImplemented()
                    return@setMethodCallHandler
                }
                val path = call.argument<String>("path")
                val dataPath = call.argument<String>("dataPath")
                val lang = call.argument<String>("lang") ?: "ckb"
                if (path == null || dataPath == null) {
                    result.error("args", "missing path or dataPath", null)
                    return@setMethodCallHandler
                }
                executor.execute {
                    try {
                        val text = recognize(path, dataPath, lang)
                        mainHandler.post { result.success(text) }
                    } catch (e: Throwable) {
                        mainHandler.post { result.error("ocr", e.message ?: e.toString(), null) }
                    }
                }
            }
    }

    private fun loadBitmap(path: String): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sample > 3000) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = BitmapFactory.decodeFile(path, opts)
            ?: throw IllegalStateException("cannot decode image")

        val rotation = try {
            when (ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) {
            0f
        }
        if (rotation != 0f) {
            val m = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated != bmp) bmp.recycle()
            bmp = rotated
        }
        return bmp
    }

    private fun recognize(path: String, dataPath: String, lang: String): String {
        val tess = TessBaseAPI()
        try {
            if (!tess.init(dataPath, lang, TessBaseAPI.OEM_LSTM_ONLY)) {
                throw IllegalStateException("Tesseract init failed for '$lang'")
            }
            tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            tess.setVariable("preserve_interword_spaces", "1")
            val bmp = loadBitmap(path)
            tess.setImage(bmp)
            val text = tess.getUTF8Text() ?: ""
            bmp.recycle()
            return text
        } finally {
            tess.recycle()
        }
    }
}
