package com.gashtiar.fastget

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    companion object { const val SITE = "https://gashtiar0.github.io/Quranxtm/fastget/" }

    lateinit var web: WebView
    var pendingShared: String = ""
    var pendingPost: String = ""
    private var resultCb: ((Int, Intent?) -> Unit)? = null
    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> resultCb?.invoke(r.resultCode, r.data); resultCb = null }
    fun launch(i: Intent, cb: (Int, Intent?) -> Unit) { resultCb = cb; runCatching { launcher.launch(i) }.onFailure { resultCb = null; cb(0, null) } }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0E0F14"); window.navigationBarColor = Color.parseColor("#181A22")
        take(intent)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        if (Build.VERSION.SDK_INT <= 28) requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 2)
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0E0F14"))
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = if (online()) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
            addJavascriptInterface(Bridge(this@MainActivity), "AndroidApp")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val u = r.url.toString()
                    if (u.startsWith(SITE)) return false
                    startActivity(Intent(this@MainActivity, BrowserActivity::class.java).setData(r.url)); return true
                }
                override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                    if (r.isForMainFrame && v.settings.cacheMode != WebSettings.LOAD_CACHE_ONLY) {
                        v.settings.cacheMode = WebSettings.LOAD_CACHE_ONLY; v.loadUrl(SITE)
                    } else if (r.isForMainFrame) v.loadDataWithBaseURL(null, OFFLINE, "text/html", "utf-8", null)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<android.net.Uri>>, p: FileChooserParams): Boolean {
                    launch(p.createIntent().putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)) { rc, d ->
                        cb.onReceiveValue(FileChooserParams.parseResult(rc, d) ?: d?.clipData?.let { c -> Array(c.itemCount) { c.getItemAt(it).uri } })
                    }
                    return true
                }
            }
        }
        setContentView(web)
        ListenerService.start(this)
        web.loadUrl(SITE)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.FG&&FG.back)?FG.back():false") { r -> if (r != "true") { if (web.canGoBack()) web.goBack() else finish() } }
            }
        })
    }

    private fun online(): Boolean = runCatching {
        val cm = getSystemService(ConnectivityManager::class.java); cm.activeNetwork != null
    }.getOrDefault(true)

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent)
        intent.getStringExtra("tab")?.let { t -> js("FG.tab", JSONObject.quote(t)) }
        if (pendingPost.isNotEmpty()) { js("FG.onPost", JSONObject.quote(pendingPost)); pendingPost = "" }
        if (pendingShared.isNotEmpty()) js("FG.onShared", JSONObject.quote(pendingShared)) }
    override fun onResume() { super.onResume(); if (::web.isInitialized) js("FG.onResume", "") }

    private fun take(i: Intent?) {
        i?.getStringExtra("post")?.let { pendingPost = it; i.removeExtra("post"); if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) } }
        if (i?.action == Intent.ACTION_SEND) pendingShared = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        i?.getStringExtra("open")?.let { pendingShared = it }
    }

    /** Call a function on the page, if it exists. */
    fun js(fn: String, args: String) = runOnUiThread {
        if (::web.isInitialized) web.evaluateJavascript("try{window.FG&&$fn&&$fn($args)}catch(e){}", null)
    }

    private val OFFLINE = """<html><body style="background:#0E0F14;color:#fff;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;text-align:center;direction:rtl">
        <div><div style="font-size:64px">⚡</div><h2>ئینتەرنێت نییە</h2><p style="color:#9297A8">بۆ یەکەمجار پێویستی بە ئینتەرنێتە</p>
        <button onclick="location.href='$SITE'" style="background:#E8344E;color:#fff;border:0;border-radius:14px;padding:12px 28px;font-size:16px">دووبارە</button></div></body></html>"""
}
