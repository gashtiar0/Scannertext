package com.gashtiar.wergeran

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class TranslateResult(val text: String, val detected: String?)

object Translator {

    private const val MAX_CHUNK = 1500

    /** Blocking — call off the main thread. */
    fun translate(text: String, from: String, to: String): TranslateResult {
        val out = StringBuilder()
        var detected: String? = null
        for (chunk in split(text)) {
            if (chunk.isBlank()) { out.append(chunk); continue }
            val r = request(chunk, from, to)
            out.append(r.text)
            if (detected == null) detected = r.detected
        }
        return TranslateResult(out.toString(), detected)
    }

    private fun request(q: String, from: String, to: String): TranslateResult {
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t" +
            "&sl=" + enc(from) + "&tl=" + enc(to) + "&q=" + enc(q)
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Wergeran/1.0")
            val code = c.responseCode
            if (code != 200) throw RuntimeException("HTTP $code")
            val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONArray(body)
            val parts = root.optJSONArray(0)
            val sb = StringBuilder()
            if (parts != null) for (i in 0 until parts.length()) {
                val seg = parts.optJSONArray(i) ?: continue
                val t = seg.opt(0)
                if (t is String) sb.append(t)
            }
            val det = root.opt(2) as? String
            return TranslateResult(sb.toString(), det)
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Split long text on line / sentence boundaries, keeping separators. */
    private fun split(text: String): List<String> {
        if (text.length <= MAX_CHUNK) return listOf(text)
        val res = mutableListOf<String>()
        var rest = text
        while (rest.length > MAX_CHUNK) {
            val window = rest.substring(0, MAX_CHUNK)
            var cut = window.lastIndexOf('\n')
            if (cut < MAX_CHUNK / 3) cut = maxOf(window.lastIndexOf(". "), window.lastIndexOf("؟"), window.lastIndexOf("? "), window.lastIndexOf("! "))
            if (cut < MAX_CHUNK / 3) cut = window.lastIndexOf(' ')
            if (cut <= 0) cut = MAX_CHUNK - 1
            res += rest.substring(0, cut + 1)
            rest = rest.substring(cut + 1)
        }
        if (rest.isNotEmpty()) res += rest
        return res
    }
}
