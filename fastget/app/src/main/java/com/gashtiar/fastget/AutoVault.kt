package com.gashtiar.fastget

import android.app.DownloadManager
import android.content.Context

/** Downloads the user chose to hide: moved into the vault as soon as they finish. */
object AutoVault {
    private fun p(c: Context) = c.getSharedPreferences("autovault", Context.MODE_PRIVATE)
    private fun set(c: Context, k: String) = p(c).getStringSet(k, emptySet())!!.toMutableSet()

    fun mark(c: Context, key: String, vault: Boolean) {
        val d = set(c, "decided"); d += key; val v = set(c, "vault"); if (vault) v += key
        p(c).edit().putStringSet("decided", d).putStringSet("vault", v).apply()
    }
    /** "vault", "normal" or null (not decided here). */
    fun dest(c: Context, key: String): String? = when { key in set(c, "vault") -> "vault"; key in set(c, "decided") -> "normal"; else -> null }

    /** Move a finished download (key "j…" engine job, "d…" download manager) into the vault. */
    fun hideKey(c: Context, key: String): Boolean = runCatching {
        Ytd.jobs.firstOrNull { "j" + it.id == key }?.let { j ->
            val u = j.uri!!; Vault.hide(c, u, j.title); runCatching { c.contentResolver.delete(u, null, null) }; Ytd.cancel(j); return true
        }
        Dl.items(c).firstOrNull { "d" + it.id == key }?.let { i -> Vault.hide(c, Dl.uri(c, i.id)!!, i.title); Dl.remove(c, i.id); return true }
        false
    }.getOrDefault(false)

    fun check(c: Context) {
        val v = set(c, "vault"); if (v.isEmpty()) return
        val items = Dl.items(c); val st = Dl.states(c, items.map { it.id })
        val left = v.filter { key ->
            if (key.startsWith("j")) {
                val j = Ytd.jobs.firstOrNull { "j" + it.id == key } ?: return@filter false
                when (j.status) { 1 -> !hideKey(c, key); 2 -> false; else -> true }
            } else {
                val id = key.drop(1).toLongOrNull() ?: return@filter false
                when (st[id]?.status) { DownloadManager.STATUS_SUCCESSFUL -> !hideKey(c, key); null, DownloadManager.STATUS_FAILED -> false; else -> true }
            }
        }.toSet()
        p(c).edit().putStringSet("vault", left).apply()
    }
}
