package com.gashtiar.dubra

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject

/** The whole app is the shop's website; edits to the site show up here with no app update. */
class MainActivity : ComponentActivity() {
    companion object { const val SITE = "https://gashtiar0.github.io/Quranxtm/dubra/" }

    lateinit var web: WebView
    var pendingPost = ""
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)); fileCb = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        take(intent)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1430")); overScrollMode = View.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = if (online()) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
            addJavascriptInterface(Bridge(this@MainActivity), "AndroidApp")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val u = r.url.toString()
                    if (u.startsWith(SITE)) return false
                    // phone, WhatsApp, maps, social pages: open them in their own apps
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, r.url)) }
                    return true
                }
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                    if (!r.isForMainFrame) return
                    if (v.settings.cacheMode != WebSettings.LOAD_CACHE_ONLY) { v.settings.cacheMode = WebSettings.LOAD_CACHE_ONLY; v.loadUrl(SITE) }
                    else v.loadDataWithBaseURL(null, OFFLINE, "text/html", "utf-8", null)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                    fileCb?.onReceiveValue(null); fileCb = cb
                    runCatching { picker.launch(p.createIntent()) }.onFailure { fileCb = null; cb.onReceiveValue(null) }
                    return true
                }
            }
        }
        setContentView(web)
        web.loadUrl(SITE)
        ListenerService.start(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.FG&&FG.back)?FG.back():false") { r -> if (r != "true") { if (web.canGoBack()) web.goBack() else finish() } }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); take(intent)
        if (pendingPost.isNotEmpty()) { js("FG.onPost", JSONObject.quote(pendingPost)); pendingPost = "" }
    }
    override fun onResume() { super.onResume(); if (::web.isInitialized) js("FG.onResume", "") }

    private fun take(i: Intent?) {
        i?.getStringExtra("post")?.let {
            pendingPost = it; i.removeExtra("post")
            if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        }
    }
    private fun online() = runCatching { getSystemService(ConnectivityManager::class.java).activeNetwork != null }.getOrDefault(true)
    fun js(fn: String, args: String) = runOnUiThread { if (::web.isInitialized) web.evaluateJavascript("try{window.FG&&$fn&&$fn($args)}catch(e){}", null) }

    private val OFFLINE = """<html><body style="background:#0B1430;color:#fff;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;text-align:center;direction:rtl">
        <div><div style="font-size:60px">📱</div><h2>ئینتەرنێت نییە</h2><p style="color:#9aa6c8">بۆ یەکەمجار پێویستی بە ئینتەرنێتە</p>
        <button onclick="location.href='$SITE'" style="background:#D4AF37;color:#0B1430;border:0;border-radius:14px;padding:12px 28px;font-size:16px">دووبارە</button></div></body></html>"""
}

/** What the page can ask the phone to do. */
class Bridge(private val a: MainActivity) {
    private val ctx get() = a.applicationContext
    private fun ui(f: () -> Unit) = a.runOnUiThread(f)
    @JavascriptInterface fun isApp() = true
    @JavascriptInterface fun bridgeVersion() = 1
    @JavascriptInterface fun appVersion(): String = runCatching { a.packageManager.getPackageInfo(a.packageName, 0).versionName }.getOrNull() ?: ""
    @JavascriptInterface fun toast(m: String) = ui { Toast.makeText(a, m, Toast.LENGTH_SHORT).show() }
    @JavascriptInterface fun isLive(): Boolean = Posts.live(ctx)
    @JavascriptInterface fun setLive(v: Boolean) { Posts.prefs(ctx).edit().putBoolean("live", v).apply(); if (v) ListenerService.start(ctx) else ListenerService.stop(ctx) }
    @JavascriptInterface fun canPopUp(): Boolean = Settings.canDrawOverlays(a)
    @JavascriptInterface fun askPopUp() = ui { runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) } }
    @JavascriptInterface fun playPostSound(kind: String, id: String) { if (id.isNotEmpty()) Posts.markShown(ctx, id); Sounds.play(ctx, kind, id) }
    @JavascriptInterface fun stopSound() = Sounds.stop()
    @JavascriptInterface fun pendingPost(): String = a.pendingPost.also { a.pendingPost = "" }
    @JavascriptInterface fun open(url: String) = ui { runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    @JavascriptInterface fun shareText(t: String) = ui { a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null)) }

    // ---- app update, only when the user taps the button (Android asks to install)
    private var updId = -1L
    private fun updFile() = java.io.File(a.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "update.apk")
    @JavascriptInterface fun updateApp(url: String): Boolean = runCatching {
        if (!url.startsWith("https://github.com/gashtiar0/")) return false
        updFile().delete()
        updId = a.getSystemService(DownloadManager::class.java).enqueue(DownloadManager.Request(Uri.parse(url))
            .setTitle("دووبرا — وەشانی نوێ").setDestinationUri(Uri.fromFile(updFile())).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE))
        true
    }.getOrDefault(false)
    @JavascriptInterface fun updateProgress(): String {
        if (updId < 0) return "{}"
        val dm = a.getSystemService(DownloadManager::class.java)
        dm.query(DownloadManager.Query().setFilterById(updId))?.use { c ->
            if (!c.moveToFirst()) return JSONObject().put("status", "fail").toString()
            val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)); val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val s = when (st) { DownloadManager.STATUS_SUCCESSFUL -> "done"; DownloadManager.STATUS_FAILED -> "fail"; else -> "run" }
            return JSONObject().put("status", s).put("p", if (total > 0) done.toDouble() / total else 0.0).toString()
        }
        return JSONObject().put("status", "fail").toString()
    }
    @JavascriptInterface fun installUpdate(): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            ui { runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName))) } }; return false
        }
        val f = updFile(); if (!f.exists()) return false
        ui {
            val u = androidx.core.content.FileProvider.getUriForFile(a, "com.gashtiar.dubra.files", f)
            a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        return true
    }
}
