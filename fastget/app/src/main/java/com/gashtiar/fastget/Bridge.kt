package com.gashtiar.fastget

import android.accounts.AccountManager
import android.app.Activity
import android.app.DownloadManager
import android.app.KeyguardManager
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.widget.Toast
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Everything the web page can ask the phone to do. All results are JSON strings. */
class Bridge(private val a: MainActivity) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ctx get() = a.applicationContext
    private var vaultOpen = false
    private var resetAllowed = false

    private fun cb(id: String, o: Any) = a.js("FG._cb", JSONObject.quote(id) + "," + o.toString())
    private fun ui(f: () -> Unit) = a.runOnUiThread(f)

    @JavascriptInterface fun isApp() = true
    @JavascriptInterface fun appVersion(): String = runCatching { a.packageManager.getPackageInfo(a.packageName, 0).versionName }.getOrNull() ?: ""
    @JavascriptInterface fun toast(m: String) = ui { Toast.makeText(a, m, Toast.LENGTH_SHORT).show() }
    @JavascriptInterface fun sharedText(): String = a.pendingShared.also { a.pendingShared = "" }
    @JavascriptInterface fun clipboard(): String = runCatching {
        val cm = a.getSystemService(ClipboardManager::class.java)
        cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(a)?.toString().orEmpty()
    }.getOrDefault("")

    // ------------------------------------------------ find what a link holds
    @JavascriptInterface fun resolve(raw: String, id: String) {
        scope.launch {
            val u = Dl.normalize(raw)
            val out = JSONObject().put("url", u)
            try {
                if (Dl.blocked(u)) { cb(id, out.put("error", "drm")); return@launch }
                suspend fun engine(): Boolean = runCatching {
                    val i = Ytd.info(u); out.put("type", "video").put("title", i.title).put("thumb", i.thumb).put("duration", i.duration); true
                }.getOrDefault(false)
                if (Dl.social(u)) { if (!engine()) out.put("error", "notfound") }
                else {
                    val r = runCatching { Dl.resolve(u) }.getOrDefault(emptyList())
                    if (r.isNotEmpty() && !r.all { it.mime.contains("html") }) {
                        out.put("type", "files").put("files", JSONArray(r.map { JSONObject().put("url", it.url).put("name", it.name).put("mime", it.mime).put("size", it.size) }))
                    } else if (!engine()) out.put("error", "nothing")
                }
            } catch (e: Throwable) { out.put("error", e.message ?: "error") }
            cb(id, out)
        }
    }

    @JavascriptInterface fun startVideo(url: String, kind: String, title: String) { Ytd.start(ctx, url, kind, title) }
    /** Title, length and a playable link, for the ✂️ cut section. */
    @JavascriptInterface fun preview(raw: String, id: String) {
        scope.launch {
            val u = Dl.normalize(raw); val out = JSONObject().put("url", u)
            try {
                val i = Ytd.info(u); out.put("title", i.title).put("thumb", i.thumb).put("duration", i.duration)
                out.put("stream", runCatching { Ytd.previewUrl(u) }.getOrDefault(""))
            } catch (e: Throwable) { out.put("error", (e.message ?: "error").lines().lastOrNull { it.contains("ERROR") } ?: (e.message ?: "error").take(200)) }
            cb(id, out)
        }
    }
    @JavascriptInterface fun engineInfo(): String = JSONObject().put("engine", Ytd.engine).put("ready", Ytd.ready).toString()

    /** Download only from start to end (seconds). */
    @JavascriptInterface fun startVideoCut(url: String, kind: String, title: String, start: Double, end: Double) {
        if (end > start && start >= 0) Ytd.start(ctx, url, kind, title, "", "%.1f-%.1f".format(java.util.Locale.US, start, end)) else Ytd.start(ctx, url, kind, title)
    }
    @JavascriptInterface fun startFile(url: String, name: String, mime: String, size: String): Boolean =
        runCatching { Dl.start(ctx, Candidate(url, name, mime, size.toLongOrNull() ?: -1)); true }.getOrDefault(false)

    // ------------------------------------------------ downloads list
    @JavascriptInterface fun list(): String {
        runCatching { AutoVault.check(ctx) }
        val arr = JSONArray()
        Ytd.jobs.forEach { j ->
            arr.put(JSONObject().put("key", "j" + j.id).put("title", j.title).put("kind", j.kind).put("status", listOf("run", "done", "fail")[j.status])
                .put("progress", j.progress.toDouble()).put("line", j.line).put("size", j.size).put("mime", j.mime).put("dest", AutoVault.dest(ctx, "j" + j.id) ?: ""))
        }
        val items = Dl.items(ctx); val st = Dl.states(ctx, items.map { it.id })
        items.forEach { it ->
            val s = st[it.id]
            val status = when (s?.status) {
                DownloadManager.STATUS_SUCCESSFUL -> "done"; DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING -> "run"
                DownloadManager.STATUS_PAUSED -> "paused"; DownloadManager.STATUS_FAILED -> "fail"; else -> "gone"
            }
            arr.put(JSONObject().put("key", "d" + it.id).put("title", it.title).put("kind", "file").put("status", status)
                .put("progress", if ((s?.total ?: 0) > 0) s!!.done.toDouble() / s.total else 0.0).put("done", s?.done ?: 0).put("size", s?.total ?: 0)
                .put("mime", s?.mime ?: "").put("time", it.time).put("dest", AutoVault.dest(ctx, "d" + it.id) ?: ""))
        }
        return arr.toString()
    }

    private fun job(key: String) = Ytd.jobs.firstOrNull { "j" + it.id == key }
    private fun item(key: String) = Dl.items(ctx).firstOrNull { "d" + it.id == key }
    private fun uriOf(key: String): Pair<Uri, String>? {
        job(key)?.let { j -> return j.uri?.let { it to j.mime } }
        item(key)?.let { i -> val s = Dl.states(ctx, listOf(i.id))[i.id]; return Dl.uri(ctx, i.id)?.let { it to (s?.mime ?: "") } }
        return null
    }

    @JavascriptInterface fun open(key: String) = ui {
        val (u, m) = uriOf(key) ?: return@ui
        val title = job(key)?.title ?: item(key)?.title ?: ""
        play(u, m, title)
    }
    private fun play(u: Uri, m: String, title: String) {
        val media = m.startsWith("video") || m.startsWith("audio") || Regex("""\.(mp4|webm|mkv|mov|m4a|mp3|aac|ogg|opus|wav|flac|3gp)$""", RegexOption.IGNORE_CASE).containsMatchIn(title)
        if (media) a.startActivity(Intent(a, PlayerActivity::class.java).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        else runCatching { a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, m.ifEmpty { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { Toast.makeText(a, "هیچ ئەپێک ئەم فایلە ناکاتەوە", Toast.LENGTH_SHORT).show() }
    }
    @JavascriptInterface fun share(key: String) = ui {
        val (u, m) = uriOf(key) ?: return@ui
        a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(m.ifEmpty { "*/*" }).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }
    @JavascriptInterface fun remove(key: String) { job(key)?.let { Ytd.cancel(it) }; item(key)?.let { Dl.remove(ctx, it.id) } }
    @JavascriptInterface fun retry(key: String) { job(key)?.let { Ytd.retry(ctx, it) }; item(key)?.let { Dl.retry(ctx, it) } }
    @JavascriptInterface fun hide(key: String): Boolean = runCatching {
        job(key)?.let { j -> val u = j.uri!!; Vault.hide(ctx, u, j.title); runCatching { ctx.contentResolver.delete(u, null, null) }; Ytd.cancel(j); return true }
        item(key)?.let { i -> Vault.hide(ctx, Dl.uri(ctx, i.id)!!, i.title); Dl.remove(ctx, i.id); return true }
        false
    }.getOrDefault(false)
    @JavascriptInterface fun openDownloads() = ui { runCatching { a.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } }

    // ------------------------------------------------ settings
    @JavascriptInterface fun getSettings(): String = JSONObject().put("wifi", Dl.wifiOnly(ctx)).put("quality", Vault.quality(ctx)).put("engine", Ytd.engine).toString()
    @JavascriptInterface fun setWifi(v: Boolean) = Dl.setWifiOnly(ctx, v)
    @JavascriptInterface fun setQuality(q: String) = Vault.setQuality(ctx, q)
    @JavascriptInterface fun updateEngine(id: String) { scope.launch { Ytd.update(ctx); cb(id, JSONObject().put("engine", Ytd.engine)) } }

    // ------------------------------------------------ in-app browser + history
    @JavascriptInterface fun browse(url: String) = ui { a.startActivity(Intent(a, BrowserActivity::class.java).setData(Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
    /** Is a page still open in the browser? {open,url,title} */
    @JavascriptInterface fun browserState(): String = JSONObject().put("open", BrowserActivity.alive).put("url", BrowserActivity.lastUrl).put("title", BrowserActivity.lastTitle).toString()
    @JavascriptInterface fun resumeBrowser() = ui { a.startActivity(Intent(a, BrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
    @JavascriptInterface fun history(): String = History.all(ctx).toString()
    @JavascriptInterface fun historyRemove(time: String) = History.remove(ctx, time.toLongOrNull() ?: 0)
    @JavascriptInterface fun historyClear() = History.clear(ctx)

    // ------------------------------------------------ picked folders and files (Snaptube, WhatsApp statuses, anything)
    /** Ask the user for a folder. hint is a path like "snaptube/download" to open the picker there. */
    @JavascriptInterface fun pickFolder(hint: String, id: String) = ui {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        if (android.os.Build.VERSION.SDK_INT >= 26) Files.initialUri(hint)?.let { i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, it) }
        a.launch(i) { _, d -> val u = d?.data; if (u != null) Files.persist(ctx, u); cb(id, JSONObject().put("uri", u?.toString() ?: "")) }
    }
    @JavascriptInterface fun pickFiles(mime: String, id: String) = ui {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime.ifBlank { "*/*" }).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        a.launch(i) { _, d ->
            val us = ArrayList<Uri>(); d?.clipData?.let { c -> for (k in 0 until c.itemCount) us += c.getItemAt(k).uri }; d?.data?.let { if (us.isEmpty()) us += it }
            us.forEach { Files.persist(ctx, it) }
            cb(id, JSONArray(us.map { Files.info(ctx, it) }))
        }
    }
    @JavascriptInterface fun folders(): String = Files.trees(ctx).toString()
    @JavascriptInterface fun listFolder(tree: String, id: String) { scope.launch { cb(id, Files.list(ctx, tree)) } }
    @JavascriptInterface fun openUri(uri: String, mime: String, name: String) = ui { play(Uri.parse(uri), mime, name) }
    @JavascriptInterface fun shareUri(uri: String, mime: String) = ui {
        a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime.ifEmpty { "*/*" }).putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }
    @JavascriptInterface fun saveUri(uri: String, id: String) { scope.launch { cb(id, JSONObject().put("ok", Files.saveToDownloads(ctx, Uri.parse(uri)))) } }
    @JavascriptInterface fun deleteUri(uri: String): Boolean = Files.delete(ctx, Uri.parse(uri))
    /** Move (or copy) picked files into the vault. uris is a JSON array of strings. */
    @JavascriptInterface fun importToVault(uris: String, move: Boolean, id: String) {
        if (!vaultOpen) { cb(id, JSONObject().put("ok", 0).put("fail", 0)); return }
        scope.launch {
            var ok = 0; var fail = 0; val arr = runCatching { JSONArray(uris) }.getOrDefault(JSONArray())
            for (k in 0 until arr.length()) {
                val u = Uri.parse(arr.getString(k))
                val name = Files.info(ctx, u).optString("name").ifBlank { "file_${System.currentTimeMillis()}" }
                if (runCatching { Vault.hide(ctx, u, name) }.isSuccess) { ok++; if (move) Files.delete(ctx, u) } else fail++
                a.js("FG.onImport", "$k,${arr.length()}")
            }
            cb(id, JSONObject().put("ok", ok).put("fail", fail))
        }
    }
    @JavascriptInterface fun bridgeVersion() = 9

    // ------------------------------------------------ posts: full screen even when the app is closed
    @JavascriptInterface fun isLive(): Boolean = Posts.live(ctx)
    @JavascriptInterface fun setLive(v: Boolean) { Posts.prefs(ctx).edit().putBoolean("live", v).apply(); if (v) ListenerService.start(ctx) else ListenerService.stop(ctx) }
    @JavascriptInterface fun canPopUp(): Boolean = android.provider.Settings.canDrawOverlays(a)
    @JavascriptInterface fun askPopUp() = ui { runCatching { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) } }
    @JavascriptInterface fun playSound(kind: String) = Sounds.play(ctx, kind)
    @JavascriptInterface fun playPostSound(kind: String, id: String) {
        // a post shown here was also seen by the background listener: mark it, ring once
        val p = Posts.prefs(ctx); val shown = p.getStringSet("shown", emptySet())!!
        p.edit().putStringSet("shown", (shown.toList().takeLast(200) + id).toSet()).apply()
        Sounds.play(ctx, kind, id)
    }
    @JavascriptInterface fun stopSound() = Sounds.stop()
    @JavascriptInterface fun pendingPost(): String = a.pendingPost.also { a.pendingPost = "" }

    // ------------------------------------------------ app update, only when the user taps the button (never forced)
    private var updId = -1L
    private fun updFile() = java.io.File(a.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "update.apk")
    @JavascriptInterface fun updateApp(url: String): Boolean = runCatching {
        if (!url.startsWith("https://github.com/gashtiar0/")) return false
        updFile().delete()
        updId = a.getSystemService(DownloadManager::class.java).enqueue(DownloadManager.Request(Uri.parse(url))
            .setTitle("Kurdfast — وەشانی نوێ").setDestinationUri(Uri.fromFile(updFile()))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE))
        true
    }.getOrDefault(false)
    /** {status: run|done|fail, p: 0..1} */
    @JavascriptInterface fun updateProgress(): String {
        if (updId < 0) return "{}"
        val s = Dl.states(ctx, listOf(updId))[updId] ?: return JSONObject().put("status", "fail").toString()
        val st = when (s.status) { DownloadManager.STATUS_SUCCESSFUL -> "done"; DownloadManager.STATUS_FAILED -> "fail"; else -> "run" }
        return JSONObject().put("status", st).put("p", if (s.total > 0) s.done.toDouble() / s.total else 0.0).toString()
    }
    /** Opens Android's installer. Returns false when the user must first allow installs from Kurdfast (settings opened). */
    @JavascriptInterface fun installUpdate(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            ui { runCatching { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName))) } }
            return false
        }
        val f = updFile(); if (!f.exists()) return false
        // install through a session: from Android 12 on, once Kurdfast has updated itself one time, later updates need no tap
        scope.launch {
            runCatching {
                val pi = a.packageManager.packageInstaller
                val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(a.packageName)
                if (android.os.Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                    val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
                    val p = android.app.PendingIntent.getBroadcast(a, id, Intent(a, InstallReceiver::class.java), flags)
                    s.commit(p.intentSender)
                }
            }.onFailure {
                // fall back to the classic installer screen
                ui {
                    val u = androidx.core.content.FileProvider.getUriForFile(a, "com.gashtiar.fastget.files", f)
                    a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            }
        }
        return true
    }

    // ------------------------------------------------ vault (the PIN never leaves the phone)
    @JavascriptInterface fun vaultState(): String = JSONObject().put("hasPin", Vault.hasPin(ctx)).put("open", vaultOpen).put("email", Vault.email(ctx))
        .put("reset", resetAllowed).put("count", Vault.files(ctx).size).toString()
    @JavascriptInterface fun vaultSetPin(pin: String): Boolean {
        if (Vault.hasPin(ctx) && !resetAllowed && !vaultOpen) return false
        if (pin.length !in 4..8 || !pin.all { it.isDigit() }) return false
        Vault.setPin(ctx, pin); resetAllowed = false; vaultOpen = true; return true
    }
    @JavascriptInterface fun vaultUnlock(pin: String): Boolean = Vault.check(ctx, pin).also { if (it) vaultOpen = true }
    @JavascriptInterface fun vaultLock() { vaultOpen = false; resetAllowed = false }
    @JavascriptInterface fun vaultNewRecovery(): String = if (vaultOpen) Vault.newRecovery(ctx) else ""
    @JavascriptInterface fun vaultRecover(code: String): Boolean = Vault.checkRecovery(ctx, code).also { if (it) resetAllowed = true }
    @JavascriptInterface fun vaultPickEmail(id: String) = ui {
        a.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)) { _, d ->
            val m = d?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (m.isNotEmpty() && vaultOpen) Vault.setEmail(ctx, m)
            cb(id, JSONObject().put("email", if (vaultOpen) m else ""))
        }
    }
    @JavascriptInterface fun vaultForgotEmail(id: String) = ui {
        val saved = Vault.email(ctx)
        if (saved.isEmpty()) { cb(id, JSONObject().put("ok", false).put("why", "noemail")); return@ui }
        a.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)) { _, d ->
            val m = d?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (m.isEmpty()) { cb(id, JSONObject().put("ok", false).put("why", "cancel")); return@launch }
            if (!m.equals(saved, true)) { cb(id, JSONObject().put("ok", false).put("why", "wrong")); return@launch }
            val km = a.getSystemService(KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            val ki = if (km?.isKeyguardSecure == true) km.createConfirmDeviceCredentialIntent("Kurdfast", "قوفڵی مۆبایلەکەت بکەرەوە") else null
            if (ki == null) { resetAllowed = true; cb(id, JSONObject().put("ok", true)) }
            else a.launch(ki) { rc, _ ->
                val ok = rc == Activity.RESULT_OK; if (ok) resetAllowed = true
                cb(id, JSONObject().put("ok", ok).put("why", if (ok) "" else "lock"))
            }
        }
    }
    @JavascriptInterface fun vaultFiles(): String {
        if (!vaultOpen) return "[]"
        return JSONArray(Vault.files(ctx).map { JSONObject().put("name", it.name).put("size", it.length()).put("mime", Vault.mime(it)).put("time", it.lastModified()) }).toString()
    }
    private fun vf(name: String): File? = if (!vaultOpen) null else File(Vault.dir(ctx), name).takeIf { it.exists() && it.parentFile == Vault.dir(ctx) }
    @JavascriptInterface fun vaultOpenFile(name: String) = ui { vf(name)?.let { play(Vault.uri(ctx, it), Vault.mime(it), it.name) } }
    @JavascriptInterface fun vaultUnhide(name: String): Boolean = vf(name)?.let { runCatching { Vault.unhide(ctx, it); true }.getOrDefault(false) } ?: false
    @JavascriptInterface fun vaultDelete(name: String): Boolean = vf(name)?.let { Vault.delete(it); true } ?: false
}
