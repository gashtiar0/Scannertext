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

    private val history = ArrayDeque<String>()

    /**
     * Natural, fluent translation with Claude. [fromName]/[toName] are English
     * language names ("auto" allowed for the source). Returns [OTHER_LANGUAGE]
     * when the line is not in the chosen source language, null on failure.
     */
    fun translateClaude(apiKey: String, text: String, fromName: String, toName: String): String? {
        val key = "claude:$fromName>$toName:$text"
        synchronized(cache) { cache[key]?.let { return it } }
        return try {
            val context = synchronized(history) { history.joinToString("\n") }
            val sourceRule = if (fromName == "auto") "" else
                "Only translate $fromName speech. If the line is not in $fromName, reply with exactly SKIP. "
            val system = "You translate film and video subtitles into $toName. " +
                "Write natural, fluent, idiomatic $toName as a skilled native subtitle translator would — " +
                "keep the full meaning, tone and emotion, not word by word. " +
                (if (toName.contains("Sorani")) "Use standard Central Kurdish (Sorani) in Arabic script with correct Kurdish letters (ڕ ڵ ێ ۆ ە ڤ). " else "") +
                sourceRule +
                "The text comes from OCR or speech recognition and may contain small errors: fix them silently. " +
                "Reply with the translation only — no quotes, notes or explanations."
            val user = (if (context.isNotEmpty()) "Previous lines (context only, do not translate):\n$context\n\n" else "") +
                "Line to translate:\n$text"
            val body = org.json.JSONObject()
                .put("model", "claude-haiku-5-5")
                .put("max_tokens", 400)
                .put("system", system)
                .put("messages", JSONArray().put(org.json.JSONObject().put("role", "user").put("content", user)))
                .toString()
            val conn = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("content-type", "application/json")
                setRequestProperty("x-api-key", apiKey)
                setRequestProperty("anthropic-version", "2023-06-01")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                lastClaudeError = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(200)
                    ?: "HTTP ${conn.responseCode}"
                conn.disconnect()
                return null
            }
            val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val content = org.json.JSONObject(resp).getJSONArray("content")
            val sb = StringBuilder()
            for (i in 0 until content.length()) {
                val part = content.getJSONObject(i)
                if (part.optString("type") == "text") sb.append(part.optString("text"))
            }
            val out = sb.toString().trim()
            if (out == "SKIP") return OTHER_LANGUAGE
            if (out.isEmpty()) return null
            synchronized(history) {
                history.addLast(text)
                while (history.size > 3) history.removeFirst()
            }
            synchronized(cache) { cache[key] = out }
            lastClaudeError = null
            out
        } catch (e: Exception) {
            lastClaudeError = e.message
            null
        }
    }

    @Volatile
    var lastClaudeError: String? = null
}
