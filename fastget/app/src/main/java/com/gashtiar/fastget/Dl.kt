package com.gashtiar.fastget

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One thing that can be downloaded. */
data class Candidate(val url: String, val name: String, val mime: String, val size: Long)

/** A download this app started. */
data class Item(val id: Long, val title: String, val url: String, val time: Long)

/** Live state of a download, read from Android's download service. */
data class State(val status: Int, val done: Long, val total: Long, val mime: String, val reason: Int)

object Dl {
    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
    @Volatile var changed = 0

    /** Sites whose rules do not allow downloading their videos. */
    private val BLOCKED = listOf("netflix.com", "spotify.com", "shahid.mbc.net", "disneyplus.com")
    fun blocked(u: String): Boolean {
        val h = runCatching { Uri.parse(u).host ?: "" }.getOrDefault("").lowercase()
        return BLOCKED.any { h == it || h.endsWith(".$it") }
    }

    private val SOCIAL = listOf("youtube.com", "youtu.be", "facebook.com", "fb.watch", "fb.com", "instagram.com", "tiktok.com",
        "twitter.com", "x.com", "snapchat.com", "vimeo.com", "dailymotion.com", "reddit.com", "threads.net", "pinterest.com",
        "soundcloud.com", "likee.video", "kwai.com", "rumble.com", "twitch.tv", "telegram.me", "t.me")
    fun social(u: String): Boolean {
        val h = runCatching { Uri.parse(u).host ?: "" }.getOrDefault("").lowercase()
        return SOCIAL.any { h == it || h.endsWith(".$it") }
    }

    /** Does this address look like a single video/post page worth offering? */
    fun looksLikeVideo(u: String): Boolean {
        if (!social(u)) return false
        val l = u.lowercase().substringBefore('#')
        return listOf("/reel", "/videos/", "/video/", "/watch?", "/shorts/", "/p/", "/tv/", "/status/", "fb.watch/", "youtu.be/",
            "/stories/", "/share/v/", "/share/r/", "/clip", "/comments/", "vimeo.com/", "dailymotion.com/video", "soundcloud.com/").any { l.contains(it) }
    }

    fun normalize(raw: String): String {
        val m = Regex("""https?://\S+""").find(raw)?.value ?: raw.trim()
        val t = m.trimEnd('.', ',', ')', ']', '"', '\'')
        return if (t.startsWith("http")) t else "https://$t"
    }

    private val MEDIA = Regex("""\.(mp4|m4v|webm|mkv|mov|3gp|mp3|m4a|aac|ogg|opus|wav|flac|pdf|zip|rar|7z|apk|epub|jpg|jpeg|png|gif|webp)(\?|#|$)""", RegexOption.IGNORE_CASE)

    private fun open(u: String, method: String = "GET"): HttpURLConnection =
        (URL(u).openConnection() as HttpURLConnection).apply {
            requestMethod = method; instanceFollowRedirects = true
            connectTimeout = 15000; readTimeout = 20000
            setRequestProperty("User-Agent", UA)
        }

    /** Looks at a link: a file → that file; a web page → the media files it contains. Runs in the background. */
    fun resolve(url: String): List<Candidate> {
        val c = open(url)
        c.setRequestProperty("Range", "bytes=0-0")
        val code = c.responseCode
        if (code >= 400) { c.disconnect(); throw Exception("HTTP $code") }
        val type = (c.contentType ?: "").substringBefore(';').trim().lowercase()
        val disp = c.getHeaderField("Content-Disposition")
        val range = c.getHeaderField("Content-Range")
        val size = range?.substringAfter('/')?.toLongOrNull() ?: c.contentLengthLong
        val final = c.url.toString()
        if (type.startsWith("text/html")) {
            c.disconnect()
            return mediaInPage(final)
        }
        c.disconnect()
        return listOf(Candidate(final, URLUtil.guessFileName(final, disp, type.ifEmpty { null }), type, size))
    }

    private fun mediaInPage(page: String): List<Candidate> {
        val c = open(page)
        val html = c.inputStream.use { s ->
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); var n = 0
            while (out.size() < 3 * 1024 * 1024 && s.read(buf).also { n = it } > 0) out.write(buf, 0, n)
            out.toString("UTF-8")
        }
        c.disconnect()
        val base = URL(page)
        val found = LinkedHashSet<String>()
        Regex("""(?:src|href|content|data-src)\s*=\s*["']([^"'<>]+)["']""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            val v = m.groupValues[1].replace("&amp;", "&")
            if (MEDIA.containsMatchIn(v)) runCatching { found.add(URL(base, v).toString()) }
        }
        Regex("""property=["']og:(video|audio)(?::url|:secure_url)?["'][^>]*content=["']([^"']+)""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            runCatching { found.add(URL(base, m.groupValues[2]).toString()) }
        }
        return found.take(60).map { u ->
            val ext = MimeTypeMap.getFileExtensionFromUrl(u)
            Candidate(u, URLUtil.guessFileName(u, null, null), MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "", -1)
        }.sortedBy { if (it.mime.startsWith("video")) 0 else if (it.mime.startsWith("audio")) 1 else 2 }
    }

    // ---------------------------------------------------------------- downloading

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("fastget", Context.MODE_PRIVATE)
    fun wifiOnly(ctx: Context) = prefs(ctx).getBoolean("wifi", false)
    fun setWifiOnly(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("wifi", v).apply(); changed++ }

    fun items(ctx: Context): List<Item> {
        val a = runCatching { JSONArray(prefs(ctx).getString("items", "[]")) }.getOrDefault(JSONArray())
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getLong("id"), it.optString("t"), it.optString("u"), it.optLong("time")) }
    }

    private fun save(ctx: Context, list: List<Item>) {
        val a = JSONArray(); list.take(300).forEach { a.put(JSONObject().put("id", it.id).put("t", it.title).put("u", it.url).put("time", it.time)) }
        prefs(ctx).edit().putString("items", a.toString()).apply(); changed++
    }

    fun start(ctx: Context, c: Candidate): Long {
        val dm = ctx.getSystemService(DownloadManager::class.java)
        val name = c.name.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "file" }
        val r = DownloadManager.Request(Uri.parse(c.url))
            .setTitle(name)
            .setDescription("داگری خێرا")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "FastGet/$name")
            .addRequestHeader("User-Agent", UA)
            .setAllowedOverMetered(!wifiOnly(ctx))
            .setAllowedOverRoaming(!wifiOnly(ctx))
        if (c.mime.isNotEmpty()) r.setMimeType(c.mime)
        val id = dm.enqueue(r)
        save(ctx, listOf(Item(id, name, c.url, System.currentTimeMillis())) + items(ctx))
        return id
    }

    fun states(ctx: Context, ids: List<Long>): Map<Long, State> {
        if (ids.isEmpty()) return emptyMap()
        val dm = ctx.getSystemService(DownloadManager::class.java)
        val out = HashMap<Long, State>()
        dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { cur ->
            val iId = cur.getColumnIndex(DownloadManager.COLUMN_ID); val iSt = cur.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val iDone = cur.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR); val iTot = cur.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val iMime = cur.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE); val iWhy = cur.getColumnIndex(DownloadManager.COLUMN_REASON)
            while (cur.moveToNext()) out[cur.getLong(iId)] = State(cur.getInt(iSt), cur.getLong(iDone), cur.getLong(iTot), cur.getString(iMime) ?: "", cur.getInt(iWhy))
        }
        return out
    }

    fun uri(ctx: Context, id: Long): Uri? = ctx.getSystemService(DownloadManager::class.java).getUriForDownloadedFile(id)

    fun remove(ctx: Context, id: Long) {
        runCatching { ctx.getSystemService(DownloadManager::class.java).remove(id) }
        save(ctx, items(ctx).filter { it.id != id })
    }

    fun retry(ctx: Context, it: Item) { remove(ctx, it.id); start(ctx, Candidate(it.url, it.title, "", -1)) }

    fun sizeText(b: Long): String = when {
        b < 0 -> "—"
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> "%.0f KB".format(b / 1024.0)
        b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1048576.0)
        else -> "%.2f GB".format(b / 1073741824.0)
    }
}
