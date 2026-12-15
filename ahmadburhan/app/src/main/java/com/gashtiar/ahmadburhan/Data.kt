package com.gashtiar.ahmadburhan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

const val TELEGRAM = "ahmadburhan648"
const val TELEGRAM_URL = "https://t.me/$TELEGRAM"

/** sound: "" none · "alarm" · "ring" · "notif" · "custom" (the owner's own sound, sent once to everyone) */
data class Post(
    val id: String, val time: Long, val title: String, val body: String,
    val link: String = "", val sound: String = "", val hasImage: Boolean = false
)

/** Small key–value store. Every change bumps [version] so the screens refresh. */
object Store {
    val version = mutableIntStateOf(0)
    private lateinit var sp: android.content.SharedPreferences
    fun init(ctx: Context) { if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("ab", Context.MODE_PRIVATE) }
    fun str(k: String, d: String = "") = sp.getString(k, d) ?: d
    fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    fun put(k: String, v: String) { sp.edit().putString(k, v).apply(); version.intValue++ }
    fun put(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply(); version.intValue++ }
}

private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

/**
 * Posts travel through ntfy.sh (a free push service): every phone keeps a live connection, so a post
 * appears within a second or two. Each post is signed with the owner's private key and checked with
 * the public key built into the app, so nobody else can send posts to the users.
 */
object Posts {
    const val SERVER = "https://ntfy.sh"
    val TOPIC = BuildConfig.TOPIC
    private const val PIN_HASH = "ff3eb20a3f80b3d23c59c1e336d1f7272348840f8da3875b87039fd5ad52179f"

    private val publicKey by lazy {
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(BuildConfig.PUBKEY, Base64.DEFAULT)))
    }

    fun latinDigits(s: String) = s.map { c -> when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); else -> c } }.joinToString("")
    fun checkPin(pin: String) = sha256("post-pin:${latinDigits(pin.trim())}".toByteArray()) == PIN_HASH

    val isOwner get() = Store.str("adminKey").isNotEmpty()

    fun isValidOwnerKey(key: String): Boolean = try {
        val k = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(key.trim(), Base64.DEFAULT)))
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(k); update("test".toByteArray()) }.sign()
        Signature.getInstance("SHA256withECDSA").apply { initVerify(publicKey); update("test".toByteArray()) }.verify(sig)
    } catch (_: Exception) { false }

    private fun payload(o: JSONObject) = listOf("ts", "k", "t", "b", "l", "snd", "h").joinToString("\n") { o.optString(it) }.toByteArray()

    private fun sign(o: JSONObject): JSONObject {
        val k = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(Store.str("adminKey"), Base64.DEFAULT)))
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(k); update(payload(o)) }.sign()
        return o.put("s", Base64.encodeToString(sig, Base64.NO_WRAP))
    }

    /** Checks the signature of a message from the topic; null if it is not genuinely from the owner. */
    fun verify(message: String): JSONObject? = try {
        val o = JSONObject(message)
        val sig = Base64.decode(o.getString("s"), Base64.DEFAULT)
        val ok = Signature.getInstance("SHA256withECDSA").apply { initVerify(publicKey); update(payload(o)) }.verify(sig)
        if (ok) o else null
    } catch (_: Exception) { null }

    private fun publish(msg: JSONObject, attachment: ByteArray?, filename: String) {
        val c: HttpURLConnection
        if (attachment != null) {
            val url = "$SERVER/$TOPIC?message=${URLEncoder.encode(msg.toString(), "UTF-8")}&filename=${URLEncoder.encode(filename, "UTF-8")}"
            c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "PUT"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 120000
            c.setFixedLengthStreamingMode(attachment.size)
            c.outputStream.use { it.write(attachment) }
        } else {
            c = URL(SERVER).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10000; c.readTimeout = 20000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(JSONObject().put("topic", TOPIC).put("message", msg.toString()).toString().toByteArray()) }
        }
        val code = c.responseCode
        val err = if (code !in 200..299) (c.errorStream?.bufferedReader()?.readText() ?: "") else ""
        c.disconnect()
        if (code !in 200..299) throw Exception("HTTP $code ${err.take(120)}")
    }

    /** Sends a post (with an optional JPEG image) to everyone. Background thread; throws on failure. */
    fun send(title: String, body: String, link: String, sound: String, image: ByteArray?) {
        val o = JSONObject().put("k", "post").put("ts", System.currentTimeMillis().toString())
            .put("t", title).put("b", body).put("l", link).put("snd", sound).put("h", image?.let { sha256(it) } ?: "")
        publish(sign(o), image, "image.jpg")
    }

    /** Sends the owner's own sound once; every phone keeps it and plays it for posts with sound "custom". */
    fun sendSound(bytes: ByteArray, name: String) {
        val o = JSONObject().put("k", "sound").put("ts", System.currentTimeMillis().toString())
            .put("t", name).put("b", "").put("l", "").put("snd", "").put("h", sha256(bytes))
        publish(sign(o), bytes, name)
    }

    // ---------- saved posts ----------
    fun dir(ctx: Context) = File(ctx.filesDir, "posts").apply { mkdirs() }
    fun imageFile(ctx: Context, id: String) = File(dir(ctx), "$id.jpg")
    fun customSound(ctx: Context) = File(ctx.filesDir, "owner_sound")

    fun all(): List<Post> {
        Store.version.intValue
        val a = try { JSONArray(Store.str("posts", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Post(it.optString("id"), it.optLong("time"), it.optString("title"), it.optString("body"),
                it.optString("link"), it.optString("sound"), it.optBoolean("img"))
        }
    }

    @Synchronized fun save(list: List<Post>) {
        val a = JSONArray()
        list.take(100).forEach {
            a.put(JSONObject().put("id", it.id).put("time", it.time).put("title", it.title).put("body", it.body)
                .put("link", it.link).put("sound", it.sound).put("img", it.hasImage))
        }
        Store.put("posts", a.toString())
    }

    @Synchronized fun add(p: Post): Boolean {
        val list = all()
        if (list.any { it.id == p.id }) return false
        save(listOf(p) + list); return true
    }

    fun delete(ctx: Context, id: String) { save(all().filter { it.id != id }); imageFile(ctx, id).delete() }

    private fun readSet() = Store.str("read").split(',').filter { it.isNotEmpty() }.toSet()
    fun isRead(id: String) = id in readSet()
    fun unread(): Int { val r = readSet(); return all().count { it.id !in r } }
    fun markRead(id: String) { if (!isRead(id)) Store.put("read", (readSet().filter { r -> all().any { it.id == r } } + id).joinToString(",")) }
    fun markAllRead() = Store.put("read", all().joinToString(",") { it.id })

    /** Handles one event line from the topic. Returns the new post to show, if any. */
    fun handle(ctx: Context, ev: JSONObject): Post? {
        val o = verify(ev.optString("message")) ?: return null
        val id = ev.optString("id")
        val attUrl = ev.optJSONObject("attachment")?.optString("url") ?: ""
        val hash = o.optString("h")
        fun download(to: File): Boolean = try {
            val bytes = URL(attUrl).openStream().use { it.readBytes() }
            if (sha256(bytes) == hash) { to.writeBytes(bytes); true } else false
        } catch (_: Exception) { false }
        return when (o.optString("k")) {
            "sound" -> { if (hash.isNotEmpty() && attUrl.isNotEmpty()) download(customSound(ctx)); null }
            "post" -> {
                if (all().any { it.id == id }) return null
                val img = hash.isNotEmpty() && attUrl.isNotEmpty() && download(imageFile(ctx, id))
                val p = Post(id, o.optString("ts").toLongOrNull() ?: System.currentTimeMillis(), o.optString("t"), o.optString("b"),
                    o.optString("l"), o.optString("snd"), img)
                if (add(p)) p else null
            }
            else -> null
        }
    }
}

/** Latest posts of the public Telegram channel, read from its public web preview (t.me/s/…). */
data class TgPost(val id: String, val text: String, val image: String, val time: String, val views: String) {
    val url get() = "$TELEGRAM_URL/$id"
}

object TgFeed {
    private fun unescape(s: String) = android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()

    fun load(before: String? = null): List<TgPost> {
        val c = URL("https://t.me/s/$TELEGRAM" + (before?.let { "?before=$it" } ?: "")).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        val html = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val parts = html.split("data-post=\"$TELEGRAM/").drop(1)
        return parts.mapNotNull { part ->
            val id = part.substringBefore('"')
            if (id.isEmpty() || !id.all { it.isDigit() }) return@mapNotNull null
            val textHtml = Regex("""class="tgme_widget_message_text[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL).find(part)?.groupValues?.get(1) ?: ""
            val img = Regex("""(?:tgme_widget_message_photo_wrap|tgme_widget_message_video_thumb|link_preview_image)[^>]*?background-image:url\('([^']+)'\)""").find(part)?.groupValues?.get(1) ?: ""
            val time = Regex("""<time datetime="([^"]+)"""").find(part)?.groupValues?.get(1) ?: ""
            val views = Regex("""tgme_widget_message_views">([^<]*)<""").find(part)?.groupValues?.get(1) ?: ""
            val text = unescape(textHtml.replace("<br/>", "\n").replace("<br>", "\n"))
            if (text.isEmpty() && img.isEmpty()) null else TgPost(id, text, img, time, views)
        }.reversed()   // newest first
    }
}

/** Tiny image loader with a memory cache (posts are few, so this is enough). */
object Images {
    private val cache = android.util.LruCache<String, Bitmap>(24)
    fun load(src: String, maxSide: Int = 1280): Bitmap? {
        cache.get(src)?.let { return it }
        return try {
            val bytes = if (src.startsWith("http")) URL(src).openStream().use { it.readBytes() } else File(src).readBytes()
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1; while (o.outWidth / (s * 2) >= maxSide || o.outHeight / (s * 2) >= maxSide) s *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })?.also { cache.put(src, it) }
        } catch (_: Exception) { null }
    }

    /** Shrinks a picked picture to a JPEG of at most 1280 px, so it uploads fast. */
    fun toJpeg(ctx: Context, uri: android.net.Uri): ByteArray? = try {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1; while (o.outWidth / (s * 2) >= 1280 || o.outHeight / (s * 2) >= 1280) s *= 2
        var b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })!!
        val m = maxOf(b.width, b.height)
        if (m > 1280) b = Bitmap.createScaledBitmap(b, b.width * 1280 / m, b.height * 1280 / m, true)
        java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
    } catch (_: Exception) { null }
}

fun fixLink(l: String): String {
    val t = l.trim()
    if (t.isEmpty()) return ""
    return if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)) t else "https://$t"
}

fun isVideo(l: String) = Regex("youtu|tiktok|vimeo|fb\\.watch|facebook\\.com/.*video|instagram\\.com/(reel|tv)|\\.mp4", RegexOption.IGNORE_CASE).containsMatchIn(l)

fun openLink(ctx: Context, link: String) {
    try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(fixLink(link))).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { android.widget.Toast.makeText(ctx, "ئەم لینکە ناکرێتەوە", android.widget.Toast.LENGTH_LONG).show() }
}
