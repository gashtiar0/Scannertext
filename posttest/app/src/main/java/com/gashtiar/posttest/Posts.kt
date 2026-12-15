package com.gashtiar.posttest

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A post that was sent to everyone. */
data class Post(val id: String, val time: Long, val title: String, val text: String)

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
            .map { Post(it.optString("id"), it.optLong("time"), it.optString("title"), it.optString("text")) }
    }

    /** Saves a post; returns false if it was already there. */
    fun add(ctx: Context, p: Post): Boolean {
        val list = all(ctx)
        if (list.any { it.id == p.id }) return false
        val a = JSONArray()
        (listOf(p) + list).take(50).forEach {
            a.put(JSONObject().put("id", it.id).put("time", it.time).put("title", it.title).put("text", it.text))
        }
        prefs(ctx).edit().putString("list", a.toString()).apply()
        return true
    }

    /** Sends a post to everyone. Runs on a background thread. Throws on failure. */
    fun send(title: String, text: String) {
        val c = URL(SERVER).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val body = JSONObject().put("topic", TOPIC).put("message", text).put("title", title).toString()
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        c.disconnect()
        if (code !in 200..299) throw Exception("HTTP $code")
    }
}
