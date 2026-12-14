package com.gashtiar.subtrans

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Translation via Google Translate's public endpoint (any language pair). */
object Translator {
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 300
    }

    /** Blocking — call from a background thread. Returns null on failure. */
    fun translate(text: String, from: String, to: String): String? {
        val key = "$from>$to:$text"
        synchronized(cache) { cache[key]?.let { return it } }
        return try {
            val q = URLEncoder.encode(text, "UTF-8")
            val url = URL(
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$from&tl=$to&dt=t&q=$q"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) SubTrans/1.0")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val parts = JSONArray(body).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val seg = parts.optJSONArray(i) ?: continue
                sb.append(seg.optString(0, ""))
            }
            val out = sb.toString().trim()
            if (out.isNotEmpty()) synchronized(cache) { cache[key] = out }
            out.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }
}
