package com.gashtiar.kashir

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kashir: the cashier system, no sign-in.
 * The page comes from GitHub (kashir/web/index.html) and is kept on the phone, so it opens offline too
 * and every change to the page reaches the app by itself (on the next start). Data stays on this phone.
 * The app adds what a page can't do: WhatsApp links, camera photos, file saves, the Hatwan dollar rate.
 */
class MainActivity : Activity() {

    companion object {
        const val HOME = "https://kashir.app/"
        const val SRC = "https://raw.githubusercontent.com/gashtiar0/Scannertext/kashir-app/kashir/web/index.html"
        const val HATWAN = "https://hatwan.co/"
        private const val REQ_FILE = 11
        private const val REQ_CAM_FOR_FILE = 12
        private const val REQ_CAM_FOR_PAGE = 13
        private val INSIDE = listOf("kashir.app")
    }

    private lateinit var web: WebView
    private lateinit var bar: ProgressBar
    private lateinit var offline: LinearLayout
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var fileParams: WebChromeClient.FileChooserParams? = null
    private var camUri: Uri? = null
    private var pagePerm: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        web = WebView(this)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF7A33"))
        }
        root.addView(bar, FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP))

        offline = buildOffline()
        root.addView(offline, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            loadWithOverviewMode = true
            useWideViewPort = true
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.addJavascriptInterface(Bridge(), "KashirApp")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean = route(req.url)

            // https://kashir.app/ is served from the copy kept on the phone
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url
                if (u.host != "kashir.app") return null
                val path = u.path ?: "/"
                if (path != "/" && path != "/index.html") return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, ByteArrayInputStream(ByteArray(0)))
                val html = pageHtml()
                return WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(html))
            }

            override fun onPageFinished(view: WebView, url: String?) {
                CookieManager.getInstance().flush()
                offline.visibility = View.GONE
            }

            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame) offline.visibility = View.VISIBLE
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                bar.progress = p
                bar.visibility = if (p >= 100) View.GONE else View.VISIBLE
            }

            // links that open a new window (target=_blank): WhatsApp, wa.me, other sites
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val tmp = WebView(this@MainActivity)
                tmp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                        val u = req.url
                        if (isInside(u)) web.loadUrl(u.toString()) else openOutside(u)
                        v.destroy()
                        return true
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = tmp
                resultMsg.sendToTarget()
                return true
            }

            // <input type=file>: photos for products, customers and the price camera
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                fileParams = params
                if (wantsImage(params) && !hasCam()) {
                    requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM_FOR_FILE)
                } else openChooser()
                return true
            }

            // live camera inside the page (works where the page is allowed to use it)
            override fun onPermissionRequest(req: PermissionRequest) {
                runOnUiThread {
                    if (!req.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) || !isInside(req.origin)) {
                        req.deny(); return@runOnUiThread
                    }
                    if (hasCam()) req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    else { pagePerm = req; requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM_FOR_PAGE) }
                }
            }
        }

        // file saves (backup, Excel lists)
        web.setDownloadListener { url, _, disposition, mime, _ ->
            val name = URLUtil.guessFileName(url, disposition, mime)
            when {
                url.startsWith("blob:") -> web.evaluateJavascript(
                    "(async()=>{try{const b=await (await fetch(${q(url)})).blob();const r=new FileReader();" +
                        "r.onload=()=>KashirApp.save(${q(name)},b.type||${q(mime ?: "")},String(r.result).split(',')[1]);r.readAsDataURL(b)}" +
                        "catch(e){KashirApp.fail(String(e))}})()", null)
                url.startsWith("data:") -> {
                    val comma = url.indexOf(',')
                    if (comma > 0) saveFile(name, mime ?: "application/octet-stream", Base64.decode(url.substring(comma + 1), Base64.DEFAULT))
                }
                else -> openOutside(Uri.parse(url))
            }
        }

        if (savedInstanceState != null) web.restoreState(savedInstanceState) else web.loadUrl(HOME)
        Thread { refreshPage() }.start()
    }

    // ---------- the page ----------
    private val pageFile get() = File(filesDir, "index.html")

    private fun okPage(b: ByteArray?) = b != null && b.size > 20000 && String(b, Charsets.UTF_8).let { it.contains("</html>") && it.contains("pos-ckb-v1") }

    /** the kept copy; first start: download it, else the copy built into the app */
    private fun pageHtml(): ByteArray {
        try { pageFile.takeIf { it.exists() }?.readBytes()?.let { if (okPage(it)) return it } } catch (e: Exception) {}
        download(SRC + "?t=" + System.currentTimeMillis())?.let { if (okPage(it)) { try { pageFile.writeBytes(it) } catch (e: Exception) {}; return it } }
        return try { assets.open("index.html").use { it.readBytes() } } catch (e: Exception) {
            "<meta charset=utf-8><body style='font-family:sans-serif;text-align:center;padding:40px' dir=rtl><h2>ئینتەرنێت نییە</h2><p>یەکەم جار ئینتەرنێت پێویستە.</p>".toByteArray()
        }
    }

    /** fetch the newest page in the background; it is used from the next start */
    private fun refreshPage() {
        val b = download(SRC + "?t=" + System.currentTimeMillis()) ?: return
        if (!okPage(b)) return
        try {
            if (pageFile.exists() && pageFile.readBytes().contentEquals(b)) return
            val tmp = File(filesDir, "index.new"); tmp.writeBytes(b); tmp.renameTo(pageFile)
        } catch (e: Exception) {}
    }

    private fun download(url: String): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 20000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        c.setRequestProperty("Cache-Control", "no-cache")
        try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
    } catch (e: Exception) { null }

    /** today's rate for 100 dollars from hatwan.co → page's window.__usd({buy,sell,at}) */
    private fun fetchUsdNow() {
        val b = download(HATWAN) ?: return
        val nums = Regex("\\b1\\d{2},\\d{3}\\b").findAll(String(b, Charsets.UTF_8)).map { it.value.replace(",", "").toInt() }.take(2).toList()
        if (nums.size < 2) return
        val js = "window.__usd&&window.__usd({buy:${nums.min()},sell:${nums.max()},at:Date.now(),src:'hatwan.co'})"
        runOnUiThread { web.evaluateJavascript(js, null) }
    }

    /** true = handled here (opened outside); false = let the WebView load it */
    private fun route(u: Uri): Boolean {
        val s = u.scheme ?: return false
        if ((s == "http" || s == "https") && isInside(u)) return false
        openOutside(u)
        return true
    }

    private fun isInside(u: Uri): Boolean {
        val h = u.host ?: return false
        return INSIDE.any { h == it || h.endsWith(".$it") }
    }

    private fun openOutside(u: Uri) {
        try {
            val i = if (u.scheme == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, u)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            val wa = u.scheme == "whatsapp" || (u.host ?: "").contains("whatsapp") || (u.host ?: "") == "wa.me"
            toast(if (wa) "وەتساپ لەسەر ئەم مۆبایلە نییە" else "ناتوانرێت بکرێتەوە")
        } catch (e: Exception) {
            toast("ناتوانرێت بکرێتەوە")
        }
    }

    // ---------- photos ----------
    private fun wantsImage(p: WebChromeClient.FileChooserParams): Boolean =
        p.acceptTypes.any { it.isEmpty() || it.startsWith("image") }

    private fun hasCam() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun cameraIntent(): Intent? {
        if (!hasCam()) return null
        return try {
            val dir = File(cacheDir, "photos").apply { mkdirs() }
            val f = File(dir, "shot_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "com.gashtiar.kashir.files", f)
            camUri = uri
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: Exception) { null }
    }

    private fun openChooser() {
        val p = fileParams
        if (p == null) { fileCb?.onReceiveValue(null); fileCb = null; return }
        camUri = null
        val cam = if (wantsImage(p)) cameraIntent() else null
        val intent: Intent = if (p.isCaptureEnabled && cam != null) cam else {
            val pick = p.createIntent()
            Intent.createChooser(pick, "وێنە").apply { if (cam != null) putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(cam)) }
        }
        try {
            startActivityForResult(intent, REQ_FILE)
        } catch (e: Exception) {
            fileCb?.onReceiveValue(null); fileCb = null
            toast("کامێرا ناکرێتەوە")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FILE) return
        var res: Array<Uri>? = null
        if (resultCode == RESULT_OK) {
            val clip = data?.clipData
            res = when {
                clip != null && clip.itemCount > 0 -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                data?.data != null -> arrayOf(data.data!!)
                camUri != null && shotTaken() -> arrayOf(camUri!!)
                else -> null
            }
        }
        fileCb?.onReceiveValue(res)
        fileCb = null
    }

    private fun shotTaken(): Boolean = try {
        contentResolver.openInputStream(camUri!!)?.use { it.read() != -1 } ?: false
    } catch (e: Exception) { false }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        val ok = results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED
        when (code) {
            REQ_CAM_FOR_FILE -> openChooser() // without the camera the gallery still works
            REQ_CAM_FOR_PAGE -> {
                pagePerm?.let { if (ok) it.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else it.deny() }
                pagePerm = null
            }
        }
    }

    // ---------- file saves ----------
    inner class Bridge {
        @JavascriptInterface
        fun save(name: String, mime: String, b64: String) {
            try { saveFile(name, mime, Base64.decode(b64, Base64.DEFAULT)) } catch (e: Exception) { toast("پاشەکەوت نەکرا") }
        }

        @JavascriptInterface
        fun fail(msg: String) { toast("پاشەکەوت نەکرا") }

        @JavascriptInterface
        fun fetchUsd() { Thread { fetchUsdNow() }.start() }
    }

    private fun saveFile(name: String, mime: String, bytes: ByteArray) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime.ifEmpty { "application/octet-stream" })
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw Exception("no uri")
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                toast("✓ پاشەکەوتکرا لە Download: $name")
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                File(dir, name).writeBytes(bytes)
                toast("✓ پاشەکەوتکرا: ${dir.absolutePath}/$name")
            }
        } catch (e: Exception) {
            toast("پاشەکەوت نەکرا")
        }
    }

    // ---------- offline screen ----------
    private fun buildOffline(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.parseColor("#0F4F4A"))
        visibility = View.GONE
        isClickable = true
        val p = dp(24)
        setPadding(p, p, p, p)
        addView(TextView(context).apply {
            text = "ئینتەرنێت نییە"
            setTextColor(Color.WHITE); textSize = 24f; gravity = Gravity.CENTER
        })
        addView(TextView(context).apply {
            text = "پەیوەندی بە ئینتەرنێتەوە بکە و دووبارە هەوڵ بدەرەوە"
            setTextColor(Color.parseColor("#CCE6E3")); textSize = 16f; gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(20))
        })
        addView(Button(context).apply {
            text = "دووبارە"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#FF7A33"))
            setOnClickListener { offline.visibility = View.GONE; web.reload() }
        }, LinearLayout.LayoutParams(dp(200), dp(56)))
    }

    private fun online(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.activeNetwork != null
    }

    // ---------- small helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun q(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"
    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        web.saveState(out)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
}
