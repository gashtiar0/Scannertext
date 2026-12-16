package com.gashtiar.fastget

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.*
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Ytd.boot(this)
    }
}

/** One video/audio job done by the yt-dlp engine. */
class Job(val id: String, val url: String, val kind: String) {
    val title = mutableStateOf("…")
    val progress = mutableStateOf(0f)
    val line = mutableStateOf("چاوەڕێیە…")
    val status = mutableStateOf(0) // 0 running, 1 done, 2 failed
    var size: Long = 0
    var uri: Uri? = null
    var mime: String = ""
}

data class Info(val title: String, val thumb: String, val duration: Int)

object Ytd {
    val ready = mutableStateOf(false)
    val engine = mutableStateOf("")
    val jobs = mutableStateListOf<Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun boot(app: Application) {
        scope.launch {
            runCatching {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                ready.value = true
                engine.value = YoutubeDL.getInstance().version(app) ?: ""
            }.onFailure { engine.value = "هەڵە: ${it.message}" }
            // keep the extractor fresh so Facebook / Instagram / TikTok keep working (this updates only the engine, never the app)
            runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
                engine.value = YoutubeDL.getInstance().version(app) ?: engine.value
            }
        }
    }

    suspend fun update(ctx: Context) = withContext(Dispatchers.IO) {
        runCatching {
            waitReady()
            YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            engine.value = YoutubeDL.getInstance().version(ctx.applicationContext) ?: engine.value
        }
    }

    suspend fun info(url: String): Info = withContext(Dispatchers.IO) {
        waitReady()
        val i = YoutubeDL.getInstance().getInfo(url)
        Info(i.title ?: "ڤیدیۆ", i.thumbnail ?: "", i.duration)
    }

    private suspend fun waitReady() { var n = 0; while (!ready.value && n++ < 100) delay(200); if (!ready.value) error("ئامادە نییە") }

    fun start(ctx: Context, url: String, kind: String, title: String) {
        val job = Job(System.currentTimeMillis().toString(), url, kind).also { it.title.value = title }
        jobs.add(0, job)
        run(ctx.applicationContext, job)
    }

    fun retry(ctx: Context, j: Job) { jobs.remove(j); start(ctx, j.url, j.kind, j.title.value) }

    fun cancel(j: Job) { runCatching { YoutubeDL.getInstance().destroyProcessById(j.id) }; jobs.remove(j) }

    private fun run(ctx: Context, job: Job) = scope.launch {
        try {
            waitReady()
            val dir = File(ctx.getExternalFilesDir(null), "tmp/${job.id}").apply { mkdirs() }
            val r = YoutubeDLRequest(job.url)
            r.addOption("-o", dir.absolutePath + "/%(title).80B.%(ext)s")
            r.addOption("--no-playlist")
            r.addOption("--no-mtime")
            when (job.kind) {
                "audio" -> { r.addOption("-x"); r.addOption("--audio-format", "mp3"); r.addOption("--audio-quality", "0") }
                "480" -> { r.addOption("-f", "bv*[height<=480]+ba/b[height<=480]/best"); r.addOption("--merge-output-format", "mp4") }
                else -> { r.addOption("-f", "bv*[height<=1080]+ba/b"); r.addOption("--merge-output-format", "mp4") }
            }
            YoutubeDL.getInstance().execute(r, job.id) { p, eta, _ ->
                job.progress.value = (p / 100f).coerceIn(0f, 1f)
                job.line.value = if (p > 0) "${p.toInt()}% · ${if (eta > 0) "${eta}چ ماوە" else "…"}" else "ئامادەکردن…"
            }
            val f = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.maxByOrNull { it.length() } ?: error("فایل دروست نەبوو")
            publish(ctx, job, f)
            dir.deleteRecursively()
            job.progress.value = 1f; job.status.value = 1; job.line.value = "✓ تەواو · ${Dl.sizeText(job.size)}"
        } catch (e: Throwable) {
            if (!jobs.contains(job)) return@launch
            job.status.value = 2
            val m = (e.message ?: "").lines().lastOrNull { it.contains("ERROR") } ?: e.message ?: "هەڵە"
            job.line.value = "❌ " + when {
                m.contains("login", true) || m.contains("private", true) -> "ئەم ڤیدیۆیە تایبەتە یان پێویستی بە چوونەژوورەوە هەیە"
                m.contains("Unsupported URL", true) -> "ئەم لینکە پشتگیری ناکرێت"
                else -> m.take(160)
            }
        }
    }

    /** Move the finished file into the public Downloads/FastGet folder. */
    private fun publish(ctx: Context, job: Job, f: File) {
        val ext = f.extension.lowercase()
        job.mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: if (job.kind == "audio") "audio/mpeg" else "video/mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, job.mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FastGet")
            }
            val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("پاشەکەوت نەکرا")
            ctx.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            job.uri = u; job.size = f.length(); f.delete()
        } else {
            val out = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FastGet/${f.name}")
            out.parentFile?.mkdirs(); f.copyTo(out, true); f.delete()
            job.size = out.length()
            job.uri = FileProvider.getUriForFile(ctx, "com.gashtiar.fastget.files", out)
        }
    }
}
