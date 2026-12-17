package com.gashtiar.fastget

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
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
class Job(val id: String, val url: String, val kind: String, val referer: String = "", val section: String = "") {
    @Volatile var title = "…"
    @Volatile var progress = 0f
    @Volatile var line = "چاوەڕێیە…"
    @Volatile var status = 0 // 0 running, 1 done, 2 failed
    var size: Long = 0
    var uri: Uri? = null
    var mime: String = ""
}

data class Info(val title: String, val thumb: String, val duration: Int)

object Ytd {
    @Volatile var ready = false
    @Volatile var engine = ""
    val jobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var appCtx: Context? = null
    @Volatile private var cookieSet = false

    /** Cookies from the in-app browser, so stories and posts you can see while logged in can be downloaded. */
    private fun withLogin(r: YoutubeDLRequest, url: String, referer: String = "") {
        val ctx = appCtx ?: return
        runCatching { r.addOption("--user-agent", android.webkit.WebSettings.getDefaultUserAgent(ctx).replace("; wv", "")) }
        if (referer.startsWith("http")) {
            // the page the video was playing on: many sites only hand out the file to their own pages
            r.addOption("--referer", referer)
            runCatching { val o = Uri.parse(referer); r.addOption("--add-header", "Origin:${o.scheme}://${o.host}") }
            cookies(ctx, r, referer)
        }
        cookies(ctx, r, url)
    }

    private fun cookies(ctx: Context, r: YoutubeDLRequest, url: String) {
        val host = runCatching { Uri.parse(url).host ?: "" }.getOrDefault("")
        if (host.isEmpty()) return
        val parts = host.split('.'); val base = if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host
        val cm = runCatching { android.webkit.CookieManager.getInstance() }.getOrNull() ?: return
        val lines = StringBuilder("# Netscape HTTP Cookie File\n")
        var any = false
        for (h in setOf(host, base, "www.$base", "m.$base")) {
            val c = cm.getCookie("https://$h/") ?: continue
            c.split(";").map { it.trim() }.filter { it.contains('=') }.forEach { kv ->
                val k = kv.substringBefore('='); val v = kv.substringAfter('=')
                lines.append(".$base\tTRUE\t/\tTRUE\t2147483647\t$k\t$v\n"); any = true
            }
        }
        if (!any) return
        val f = File(ctx.cacheDir, "cookies_$base.txt"); f.writeText(lines.toString())
        if (cookieSet) return       // one cookie file per request (the page's own site wins)
        cookieSet = true
        r.addOption("--cookies", f.absolutePath)
    }

    fun boot(app: Application) {
        appCtx = app
        scope.launch {
            runCatching {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                ready = true
                engine = YoutubeDL.getInstance().version(app) ?: ""
            }.onFailure { engine = "هەڵە: ${it.message}" }
            // keep the extractor fresh so Facebook / Instagram / TikTok keep working (this updates only the engine, never the app)
            runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
                engine = YoutubeDL.getInstance().version(app) ?: engine
            }
        }
    }

    suspend fun update(ctx: Context) = withContext(Dispatchers.IO) {
        runCatching {
            waitReady()
            YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            engine = YoutubeDL.getInstance().version(ctx.applicationContext) ?: engine
        }
    }

    /** A playable link (video+sound in one file) so the page can show the video before downloading. */
    suspend fun previewUrl(url: String): String = withContext(Dispatchers.IO) {
        waitReady()
        val rq = YoutubeDLRequest(url); cookieSet = false; withLogin(rq, url)
        rq.addOption("--no-playlist"); rq.addOption("-g")
        rq.addOption("-f", "b[vcodec!=none][acodec!=none][height<=720]/b[vcodec!=none][acodec!=none]/b")
        YoutubeDL.getInstance().execute(rq).out.lines().firstOrNull { it.startsWith("http") }?.trim() ?: ""
    }

    suspend fun info(url: String, referer: String = ""): Info = withContext(Dispatchers.IO) {
        waitReady()
        val rq = YoutubeDLRequest(url); cookieSet = false; withLogin(rq, url, referer); rq.addOption("--no-playlist")
        val i = YoutubeDL.getInstance().getInfo(rq)
        Info(i.title ?: "ڤیدیۆ", i.thumbnail ?: "", i.duration)
    }

    private suspend fun waitReady() { var n = 0; while (!ready && n++ < 100) delay(200); if (!ready) error("ئامادە نییە") }

    /** section = "start-end" in seconds: only that part of the video is downloaded. */
    fun start(ctx: Context, url: String, kind: String, title: String, referer: String = "", section: String = ""): Job {
        val job = Job(System.currentTimeMillis().toString(), url, kind, referer, section).also { it.title = if (section.isEmpty()) title else "✂️ $title" }
        jobs.add(0, job)
        run(ctx.applicationContext, job)
        return job
    }

    fun retry(ctx: Context, j: Job) { jobs.remove(j); start(ctx, j.url, j.kind, j.title.removePrefix("✂️ "), j.referer, j.section) }

    fun cancel(j: Job) { runCatching { YoutubeDL.getInstance().destroyProcessById(j.id) }; jobs.remove(j) }

    private fun run(ctx: Context, job: Job) = scope.launch {
        try {
            waitReady()
            val dir = File(ctx.getExternalFilesDir(null), "tmp/${job.id}").apply { mkdirs() }
            val r = YoutubeDLRequest(job.url)
            r.addOption("-o", dir.absolutePath + "/%(title).80B.%(ext)s")
            r.addOption("--no-playlist")
            if (job.section.matches(Regex("""\d+(\.\d+)?-\d+(\.\d+)?"""))) {
                r.addOption("--download-sections", "*" + job.section)
                r.addOption("--force-keyframes-at-cuts")
            }
            r.addOption("--no-mtime")
            synchronized(this@Ytd) { cookieSet = false; withLogin(r, job.url, job.referer) }
            when (job.kind) {
                "audio" -> { r.addOption("-x"); r.addOption("--audio-format", "mp3"); r.addOption("--audio-quality", "0") }
                "480" -> { r.addOption("-f", "bv*[height<=480]+ba/b[height<=480]/best"); r.addOption("--merge-output-format", "mp4") }
                else -> { r.addOption("-f", "bv*[height<=1080]+ba/b"); r.addOption("--merge-output-format", "mp4") }
            }
            YoutubeDL.getInstance().execute(r, job.id) { p, eta, _ ->
                job.progress = (p / 100f).coerceIn(0f, 1f)
                job.line = if (p > 0) "${p.toInt()}% · ${if (eta > 0) "${eta}چ ماوە" else "…"}" else "ئامادەکردن…"
            }
            val f = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.maxByOrNull { it.length() } ?: error("فایل دروست نەبوو")
            publish(ctx, job, f)
            dir.deleteRecursively()
            job.progress = 1f; job.status = 1; job.line = "✓ تەواو · ${Dl.sizeText(job.size)}"
        } catch (e: Throwable) {
            if (!jobs.contains(job)) return@launch
            job.status = 2
            val m = (e.message ?: "").lines().lastOrNull { it.contains("ERROR") } ?: e.message ?: "هەڵە"
            job.line = "❌ " + when {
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
