package com.gashtiar.fastget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Pages visited in the in-app browser. Stays on the phone only. */
object History {
    private fun p(c: Context) = c.getSharedPreferences("history", Context.MODE_PRIVATE)
    fun all(c: Context): JSONArray = runCatching { JSONArray(p(c).getString("h", "[]")) }.getOrDefault(JSONArray())
    private fun save(c: Context, a: JSONArray) = p(c).edit().putString("h", a.toString()).apply()

    fun add(c: Context, url: String, title: String) {
        if (!url.startsWith("http")) return
        val old = all(c); val a = JSONArray()
        a.put(JSONObject().put("url", url).put("title", title.ifBlank { url }).put("time", System.currentTimeMillis()))
        for (i in 0 until old.length()) { val o = old.getJSONObject(i); if (o.optString("url") != url && a.length() < 400) a.put(o) }
        save(c, a)
    }
    fun remove(c: Context, time: Long) {
        val old = all(c); val a = JSONArray()
        for (i in 0 until old.length()) { val o = old.getJSONObject(i); if (o.optLong("time") != time) a.put(o) }
        save(c, a)
    }
    fun clear(c: Context) = save(c, JSONArray())
}
