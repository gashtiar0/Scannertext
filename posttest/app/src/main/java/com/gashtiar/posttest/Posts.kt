package com.gashtiar.posttest

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A post that was sent to everyone. */
/** sound: "" none · "notif" · "ring" · "alarm" · "file" (soundUrl = the attached audio) */
data class Post(val id: String, val time: Long, val title: String, val text: String, val link: String = "",
                val sound: String = "", val soundUrl: String = "")

/**
 * Posts travel through ntfy.sh, a free public push service: the sender publishes to a topic and
 * every phone keeps a connection open to that topic, so a post shows up within a second.
 */
object Posts {
    const val SERVER = "https://ntfy.sh"
    val TOPIC = BuildConfig.TOPIC

    // only the SHA-256 of the sender's password is stored
    private const val PIN_HASH = "ff3eb20a3f80b3d23c59c1e336d1f7272348840f8da3875b87039fd5ad52179f"
    fun checkPin(pin: String): Boolean {
        val latin = pin.trim().map { c -> when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); else -> c } }.joinToString("")
        val d = java.security.MessageDigest.getInstance("SHA-256").digest("post-pin:$latin".toByteArray())
        return d.joinToString("") { "%02x".format(it) } == PIN_HASH
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("posts", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("enabled", true)
    fun setEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("enabled", v).apply()
    fun lastId(ctx: Context) = prefs(ctx).getString("lastId", "") ?: ""
    fun setLastId(ctx: Context, id: String) = prefs(ctx).edit().putString("lastId", id).apply()

    fun all(ctx: Context): List<Post> {
        val a = try { JSONArray(prefs(ctx).getString("list", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Post(it.optString("id"), it.optLong("time"), it.optString("title"), it.optString("text"), it.optString("link"),
                         it.optString("sound"), it.optString("soundUrl")) }
    }

    /** Saves a post; returns false if it was already there. */
    fun add(ctx: Context, p: Post): Boolean {
        val list = all(ctx)
        if (list.any { it.id == p.id }) return false
        val a = JSONArray()
        (listOf(p) + list).take(50).forEach {
            a.put(JSONObject().put("id", it.id).put("time", it.time).put("title", it.title).put("text", it.text).put("link", it.link)
                .put("sound", it.sound).put("soundUrl", it.soundUrl))
        }
        prefs(ctx).edit().putString("list", a.toString()).apply()
        return true
    }

    // ---- the owner's profile settings (only on the sender's phone) ----
    fun sound(ctx: Context) = prefs(ctx).getString("sound", "alarm") ?: "alarm"
    fun setSound(ctx: Context, v: String) = prefs(ctx).edit().putString("sound", v).apply()
    fun soundName(ctx: Context) = prefs(ctx).getString("soundName", "") ?: ""
    fun setSoundName(ctx: Context, v: String) = prefs(ctx).edit().putString("soundName", v).apply()
    fun senderName(ctx: Context) = prefs(ctx).getString("sender", "") ?: ""
    fun setSenderName(ctx: Context, v: String) = prefs(ctx).edit().putString("sender", v).apply()
    fun soundFile(ctx: Context) = java.io.File(ctx.filesDir, "post_sound")

    /**
     * Sends a post to everyone. Runs on a background thread. Throws on failure.
     * With sound "file" the chosen audio is attached, so every phone can download and play it.
     */
    fun send(ctx: Context, title: String, text: String, link: String = "") {
        val sound = sound(ctx)
        val sender = senderName(ctx)
        val fullTitle = if (sender.isNotBlank()) (if (title.isNotBlank()) "$title — $sender" else sender) else title
        val f = soundFile(ctx)
        if (sound == "file" && f.exists()) {
            fun q(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
            val url = "$SERVER/$TOPIC?message=${q(text.ifBlank { " " })}&title=${q(fullTitle)}&tags=snd-file" +
                (if (link.isNotEmpty()) "&click=${q(link)}" else "") + "&filename=${q(soundName(ctx).ifBlank { "sound.mp3" })}"
            val c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "PUT"; c.doOutput = true
            c.connectTimeout = 15000; c.readTimeout = 120000
            c.setFixedLengthStreamingMode(f.length())
            c.outputStream.use { o -> f.inputStream().use { it.copyTo(o) } }
            val code = c.responseCode
            c.disconnect()
            if (code !in 200..299) throw Exception("HTTP $code")
            return
        }
        val c = URL(SERVER).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val body = JSONObject().put("topic", TOPIC).put("message", text.ifBlank { " " }).put("title", fullTitle)
            .put("tags", JSONArray().put("snd-" + (if (sound == "file") "alarm" else sound.ifBlank { "none" })))
            .apply { if (link.isNotEmpty()) put("click", link) }.toString()
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        c.disconnect()
        if (code !in 200..299) throw Exception("HTTP $code")
    }
}

/** Adds https:// to a bare address like youtube.com/... */
fun fixLink(l: String): String {
    val t = l.trim()
    if (t.isEmpty()) return ""
    return if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)) t else "https://$t"
}

fun isVideo(l: String) = Regex("youtu|tiktok|vimeo|fb\\.watch|facebook\\.com/.*video|instagram\\.com/(reel|tv)|\\.mp4", RegexOption.IGNORE_CASE).containsMatchIn(l)

fun openLink(ctx: android.content.Context, link: String) {
    try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(fixLink(link))).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { android.widget.Toast.makeText(ctx, "ئەم لینکە ناکرێتەوە", android.widget.Toast.LENGTH_LONG).show() }
}
