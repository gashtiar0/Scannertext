package com.gashtiar.ahmadburhan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts

/**
 * The app shows the website, so any change made to the site appears in the app right away —
 * no new app version needed. New posts still pop up full screen through ListenerService.
 */
class MainActivity : ComponentActivity() {
    companion object { const val SITE = "https://gashtiar0.github.io/Quranxtm/ahmadburhan/" }

    private lateinit var web: WebView
    private lateinit var offline: TextView
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data
        fileCallback?.onReceiveValue(if (r.resultCode == RESULT_OK && uri != null) arrayOf(uri) else null)
        fileCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.statusBarColor = Color.parseColor("#1A2A63")
        window.navigationBarColor = Color.parseColor("#070E24")
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ListenerService.start(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0B1430")) }
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1430"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                    val u = req.url.toString()
                    if (u.startsWith(SITE)) return false
                    openOutside(u); return true          // Telegram, YouTube… open in their own apps
                }
                override fun onPageFinished(v: WebView, url: String) { offline.visibility = View.GONE }
                override fun onReceivedError(v: WebView, req: WebResourceRequest, err: WebResourceError) {
                    if (req.isForMainFrame) offline.visibility = View.VISIBLE
                }
            }
            webChromeClient = object : WebChromeClient() {
                // window.open(...) / target=_blank → open outside the app
                override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, msg: Message): Boolean {
                    val tmp = WebView(this@MainActivity)
                    tmp.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(w: WebView, r: WebResourceRequest): Boolean { openOutside(r.url.toString()); w.destroy(); return true }
                    }
                    (msg.obj as WebView.WebViewTransport).webView = tmp
                    msg.sendToTarget(); return true
                }
                // picture / sound picker for the owner page
                override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                    fileCallback?.onReceiveValue(null); fileCallback = cb
                    val type = p.acceptTypes.firstOrNull { it.isNotBlank() } ?: "*/*"
                    return try { pickFile.launch(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)); true }
                    catch (_: Exception) { fileCallback = null; false }
                }
            }
        }
        web.addJavascriptInterface(Bridge(), "AndroidApp")
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        offline = TextView(this).apply {
            text = "🌐 ئینتەرنێت نییە\n\nکرتە بکە بۆ هەوڵدانەوە"
            textSize = 18f; setTextColor(Color.parseColor("#E2BE6A")); gravity = android.view.Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1430")); visibility = View.GONE
            setOnClickListener { load() }
        }
        root.addView(offline, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (web.canGoBack()) web.goBack() else finish() }
        })
        if (savedInstanceState == null) load() else web.restoreState(savedInstanceState)

        // posts can only pop up by themselves with this permission
        if (!Settings.canDrawOverlays(this)) {
            android.widget.Toast.makeText(this, "ڕێگە بدە بە «پیشاندان لەسەر ئەپەکانی تر» تا پۆستە نوێکان یەکسەر لەسەر شاشە دەربکەون", android.widget.Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }
    }

    /** "app=1" tells the site it runs inside the app (the app itself pops up new posts). The time part skips old cached copies. */
    private fun load() { offline.visibility = View.GONE; web.loadUrl("$SITE?app=1&v=${System.currentTimeMillis() / 60000}") }

    private fun openOutside(u: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    /** Lets the site's settings page switch the app's own pop-up posts and their sound on and off. */
    inner class Bridge {
        @JavascriptInterface fun isLive(): Boolean = Store.bool("live", true)
        @JavascriptInterface fun setLive(on: Boolean) {
            Store.put("live", on)
            runOnUiThread { if (on) ListenerService.start(this@MainActivity) else ListenerService.stop(this@MainActivity) }
        }
        @JavascriptInterface fun isMuted(): Boolean = Store.bool("mute", false)
        @JavascriptInterface fun setMuted(on: Boolean) { Store.put("mute", on) }
        @JavascriptInterface fun canPopUp(): Boolean = Settings.canDrawOverlays(this@MainActivity)
        @JavascriptInterface fun askPopUp() {
            runOnUiThread { try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {} }
        }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); web.saveState(out) }
    override fun onResume() { super.onResume(); web.onResume(); web.evaluateJavascript("window.appResume && appResume()", null) }
    override fun onPause() { web.onPause(); super.onPause() }
}
