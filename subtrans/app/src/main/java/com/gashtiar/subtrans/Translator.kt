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
    /** Marker result: the text is in another language than the chosen one → ignore it. */
    const val OTHER_LANGUAGE = "\u0000other"

    fun translate(text: String, from: String, to: String): String? {
        val key = "$from>$to:$text"
        synchronized(cache) { cache[key]?.let { return it } }
        return try {
            val q = URLEncoder.encode(text, "UTF-8")
            val url = URL(
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$to&dt=t&q=$q"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) SubTrans/1.0")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val root = JSONArray(body)
            // Only the chosen caption language: skip lines detected as another language
            // (short lines are kept, detection is unreliable on 1-3 words).
            val detected = root.optString(2, "")
            val words = text.split(Regex("\\s+")).size
            if (from != "auto" && detected.isNotEmpty() && words >= 4 &&
                !sameLang(detected, from)
            ) {
                return OTHER_LANGUAGE
            }
            val parts = root.getJSONArray(0)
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

    private fun sameLang(a: String, b: String): Boolean {
        fun norm(x: String) = when (val l = x.lowercase()) {
            "he" -> "iw"
            "jv" -> "jw"
            "zh", "zh-cn", "zh-tw" -> "zh"
            else -> l
        }
        return norm(a) == norm(b)
    }
}
