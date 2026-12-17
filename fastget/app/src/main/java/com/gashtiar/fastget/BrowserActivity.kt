package com.gashtiar.fastget

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import kotlinx.coroutines.*

/** In-app browser for any website. Whenever a video or audio shows up on a page, it asks: download it? */
class BrowserActivity : Activity() {
    companion object { @Volatile var alive = false; @Volatile var lastUrl = ""; @Volatile var lastTitle = "" }
    private var badge: TextView? = null
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var web: WebView
    private lateinit var bar: EditText
    private lateinit var prog: ProgressBar
    private lateinit var backBtn: TextView
    private lateinit var fwdBtn: TextView
    private lateinit var card: LinearLayout
    private lateinit var cardSub: TextView
    private lateinit var cardTitle: TextView
    private lateinit var yes: TextView
    private lateinit var qLabel: TextView
    private lateinit var qRow: LinearLayout
    private lateinit var hRow: LinearLayout
    private var chosenQ = "best"
    private var chosenHide = false
    private var chosenCut = false
    private lateinit var cRow: LinearLayout

    private fun small(t: String) = TextView(this).apply { text = t; textSize = 12f; setTextColor(Color.parseColor("#D9FFFFFF")); setPadding(dp(2), dp(12), dp(2), dp(6)) }
    private fun pills(opts: List<Pair<String, String>>, pick: (String) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        opts.forEachIndexed { i, (k, l) ->
            addView(TextView(this@BrowserActivity).apply {
                tag = k; text = l; textSize = 13f; gravity = Gravity.CENTER; setPadding(dp(4), dp(10), dp(4), dp(10)); setOnClickListener { pick(k) }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(6) })
        }
    }
    private fun paint() {
        fun row(r: LinearLayout, on: (String) -> Boolean) { for (i in 0 until r.childCount) { val t = r.getChildAt(i) as TextView; val sel = on(t.tag as String)
            t.background = round(if (sel) Color.WHITE else 0x33FFFFFF, 12); t.setTextColor(if (sel) RED else Color.WHITE); t.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT } }
        row(qRow) { it == chosenQ }; row(hRow) { (it == "1") == chosenHide }; row(cRow) { (it == "1") == chosenCut }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val asked = HashSet<String>()     // what we already asked about on this page
    private var media: String? = null         // a direct media address found on the page
    private var pageUrl = ""
    private var pageAsked = false

    private val RED = Color.parseColor("#E8344E"); private val BG = Color.parseColor("#0E0F14")
    private val CARD = Color.parseColor("#181A22"); private val CARD2 = Color.parseColor("#22252F"); private val MUTED = Color.parseColor("#9297A8")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }

    private val MEDIA = Regex("""\.(mp4|m4v|webm|mkv|mov|3gp|m3u8|mpd|mp3|m4a|aac|ogg|opus|wav|flac)(\?|$)""", RegexOption.IGNORE_CASE)

    // watches every <video>/<audio> on the page and tells us when one plays
    private val WATCH = """(function(){if(window.__fg)return;window.__fg=1;
      function rep(m){try{var s=m.currentSrc||m.src||'';if(!s){var x=m.querySelector('source');if(x)s=x.src}FGB.found(s,location.href)}catch(e){}}
      document.addEventListener('play',function(e){var t=e.target;if(t&&(t.tagName=='VIDEO'||t.tagName=='AUDIO'))rep(t)},true);
      function scan(){var v=document.querySelectorAll('video,audio');for(var i=0;i<v.length;i++){if(!v[i].__fg){v[i].__fg=1;if(v[i].tagName=='VIDEO'&&(v[i].currentSrc||v[i].src||v[i].querySelector('source')))rep(v[i])}}}
      scan();setInterval(scan,2000)})()"""

    inner class Hook {
        @JavascriptInterface fun found(src: String, page: String) = runOnUiThread { offer(src, page) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = CARD; window.navigationBarColor = BG
        val root = FrameLayout(this).apply { setBackgroundColor(BG) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // ---------- top bar
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(CARD); setPadding(dp(4), dp(6), dp(4), dp(6)); layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun icon(t: String, f: () -> Unit) = TextView(this).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(dp(10), dp(6), dp(10), dp(6)); setOnClickListener { f() }
        }
        backBtn = icon("‹") { if (web.canGoBack()) web.goBack() }.apply { textSize = 30f }
        fwdBtn = icon("›") { if (web.canGoForward()) web.goForward() }.apply { textSize = 30f }
        bar = EditText(this).apply {
            setSingleLine(); textSize = 14f; setTextColor(Color.WHITE); setHintTextColor(MUTED); hint = "گەڕان یان ناونیشان"
            background = round(CARD2, 14); setPadding(dp(12), dp(8), dp(12), dp(8)); imeOptions = EditorInfo.IME_ACTION_GO; selectAll()
            setSelectAllOnFocus(true)
            setOnEditorActionListener { v, _, _ -> go(v.text.toString()); true }
        }
        top.addView(icon("⌂") { finish() }.apply { setTextColor(RED) })
        top.addView(backBtn); top.addView(fwdBtn)
        top.addView(bar, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        top.addView(icon("⟳") { web.reload() })
        col.addView(top)
        prog = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(RED); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(BG)
        }
        col.addView(prog, LinearLayout.LayoutParams(MATCH_PARENT, dp(3)))

        // ---------- the page
        web = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true; settings.loadWithOverviewMode = true; settings.useWideViewPort = true
            settings.setSupportZoom(true); settings.builtInZoomControls = true; settings.displayZoomControls = false
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(Hook(), "FGB")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val s = r.url.scheme.orEmpty()
                    if (s == "http" || s == "https") return false
                    if (s == "intent") return true
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, r.url)) }; return true
                }
                override fun onPageStarted(v: WebView, url: String, f: Bitmap?) { changed(url) }
                override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) { changed(url) }
                override fun onPageFinished(v: WebView, url: String) { v.evaluateJavascript(WATCH, null); History.add(applicationContext, url, v.title ?: url) }
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    val u = r.url.toString()
                    if (MEDIA.containsMatchIn(u) && !u.contains(".ts?") ) runOnUiThread { offer(u, pageUrl) }
                    return null
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(v: WebView, p: Int) { prog.progress = p; prog.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE }
                override fun onReceivedTitle(v: WebView, t: String?) { }
            }
            setDownloadListener { url, _, cd, mime, len ->
                val c = Candidate(url, URLUtil.guessFileName(url, cd, mime), mime ?: "", len)
                ask("دایبەزێنم؟", c.name) { _, h -> AutoVault.mark(applicationContext, "d" + Dl.start(applicationContext, c), h); toast(if (h) "⬇ دەستی پێکرد · 🔒 دەشاردرێتەوە" else "⬇ دەستی پێکرد") }
            }
        }
        web.setOnLongClickListener {
            val h = web.hitTestResult
            if (h.type == WebView.HitTestResult.IMAGE_TYPE || h.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                val src = h.extra ?: return@setOnLongClickListener false
                if (!src.startsWith("http")) return@setOnLongClickListener false
                var name = URLUtil.guessFileName(src, null, "image/jpeg"); if (!name.contains('.')) name += ".jpg"
                ask("وێنەکە دابەزێنم؟", name) { _, h -> AutoVault.mark(applicationContext, "d" + Dl.start(applicationContext, Candidate(src, name, "image/jpeg", -1)), h); toast(if (h) "⬇ دەستی پێکرد · 🔒 دەشاردرێتەوە" else "⬇ دەستی پێکرد") }
                true
            } else false
        }
        col.addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        col.addView(navBar())

        // ---------- "download?" card
        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16)); elevation = dp(12).toFloat()
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(RED, Color.parseColor("#8B1E3F"))).apply { cornerRadius = dp(24).toFloat() }
            visibility = View.GONE; layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        cardTitle = TextView(this).apply { text = "⬇  دایبەزێنم؟"; textSize = 19f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }
        card.addView(cardTitle)
        cardSub = TextView(this).apply { textSize = 13f; setTextColor(Color.parseColor("#E6FFFFFF")); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        card.addView(cardSub)
        // 1. quality
        qLabel = small("کوالیتی"); card.addView(qLabel)
        qRow = pills(listOf("best" to "🎬 1080p", "480" to "📱 480p", "audio" to "🎵 MP3")) { chosenQ = it; paint() }
        card.addView(qRow)
        // 2. hide?
        card.addView(small("شاردنەوە"))
        hRow = pills(listOf("0" to "📂 نا، ئاسایی", "1" to "🔒 بەڵێ، بیشارەوە")) { chosenHide = it == "1"; paint() }
        card.addView(hRow)
        // ✂️ the whole video or only a part
        cRow = pills(listOf("0" to "🎬 هەمووی", "1" to "✂️ بڕینی بەشێک")) { chosenCut = it == "1"; paint() }
        card.addView(cRow)
        // 3. download
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0); gravity = Gravity.CENTER_VERTICAL }
        yes = TextView(this).apply {
            text = "⬇  دابەزێنە"; gravity = Gravity.CENTER; textSize = 17f; setTextColor(RED); typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(14), 0, dp(14)); background = round(Color.WHITE, 16)
        }
        val no = TextView(this).apply {
            text = "✕"; gravity = Gravity.CENTER; textSize = 18f; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setStroke(dp(1), Color.WHITE); cornerRadius = dp(16).toFloat() }
            setOnClickListener { hideCard() }
        }
        btns.addView(yes, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        btns.addView(no, LinearLayout.LayoutParams(dp(52), dp(52)))
        card.addView(btns)
        root.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(84)) })

        // ---------- always-there download button
        val fab = TextView(this).apply {
            text = "⬇"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; elevation = dp(8).toFloat()
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED) }
            setOnClickListener { val m = media; ask("دایبەزێنم؟", web.title ?: pageUrl, video = true) { q, h -> downloadPage(m, q, h) } }
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(18), 0, dp(18), dp(92)) })
        card.bringToFront()

        setContentView(root)
        go(intent?.dataString ?: "https://www.google.com/")
    }

    /** The same four buttons as the main screen, always at the bottom. */
    private fun navBar(): LinearLayout {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(CARD); layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(0, dp(6), 0, dp(6)) }
        fun item(icon: Int, label: String, tab: String, on: Boolean): View {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val pill = FrameLayout(this).apply { if (on) background = round(RED, 16) }
            val iv = ImageView(this).apply { setImageResource(icon); setColorFilter(if (on) Color.WHITE else MUTED) }
            pill.addView(iv, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            if (tab == "list") {
                badge = TextView(this).apply { textSize = 10f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
                    background = GradientDrawable().apply { setColor(RED); cornerRadius = dp(9).toFloat(); setStroke(dp(2), CARD) }; visibility = View.GONE; setPadding(dp(4), 0, dp(4), 0) }
                pill.addView(badge, FrameLayout.LayoutParams(WRAP_CONTENT, dp(18), Gravity.TOP or Gravity.END).apply { topMargin = -dp(2); marginEnd = dp(8) })
            }
            box.addView(pill, LinearLayout.LayoutParams(dp(58), dp(32)))
            box.addView(TextView(this).apply { text = label; textSize = 11f; setTextColor(if (on) RED else MUTED); if (on) typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER })
            box.setOnClickListener {
                if (tab == "sites") return@setOnClickListener
                startActivity(Intent(this, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            return box
        }
        listOf(Triple(R.drawable.nav_dl, "داگرتن", "home"), Triple(R.drawable.nav_web, "ماڵپەڕەکان", "sites"),
            Triple(R.drawable.nav_list, "داگیراوەکان", "list"), Triple(R.drawable.nav_set, "ڕێکخستن", "set")).forEach { (i, l, t) ->
            bar.addView(item(i, l, t, t == "sites"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        return bar
    }

    /** Red number on «داگیراوەکان» while something is downloading. */
    private val tick = object : Runnable {
        override fun run() {
            Thread {
                runCatching { AutoVault.check(applicationContext) }
                val n = Ytd.jobs.count { it.status == 0 } + runCatching {
                    val items = Dl.items(applicationContext)
                    Dl.states(applicationContext, items.map { it.id }).values.count { it.status == android.app.DownloadManager.STATUS_RUNNING || it.status == android.app.DownloadManager.STATUS_PENDING }
                }.getOrDefault(0)
                runOnUiThread { badge?.let { b -> b.text = if (n > 9) "9+" else "$n"; b.visibility = if (n > 0) View.VISIBLE else View.GONE } }
            }.start()
            ticker.postDelayed(this, 1500)
        }
    }
    override fun onResume() { super.onResume(); alive = true; ticker.post(tick) }
    override fun onPause() { super.onPause(); ticker.removeCallbacks(tick); lastUrl = pageUrl; lastTitle = web.title ?: pageUrl }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); i.dataString?.let { if (it != pageUrl) go(it) } }
    override fun onBackPressed() { if (card.visibility == View.VISIBLE) hideCard() else if (web.canGoBack()) web.goBack() else super.onBackPressed() }
    override fun onDestroy() { alive = false; ticker.removeCallbacks(tick); scope.cancel(); web.destroy(); super.onDestroy() }

    private fun go(raw: String) {
        val t = raw.trim(); if (t.isEmpty()) return
        val u = if (t.startsWith("http")) t else if (t.contains('.') && !t.contains(' ')) "https://$t" else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
        web.loadUrl(u); bar.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(bar.windowToken, 0)
    }

    private fun changed(url: String) {
        if (url.substringBefore('#') != pageUrl.substringBefore('#')) { pageUrl = url; media = null; asked.clear(); pageAsked = false }
        if (!bar.hasFocus()) bar.setText(url.removePrefix("https://").removePrefix("www."))
        backBtn.alpha = if (web.canGoBack()) 1f else 0.3f; fwdBtn.alpha = if (web.canGoForward()) 1f else 0.3f
        if (Dl.looksLikeVideo(url)) offer("", url)
    }

    /** A video or audio appeared somewhere on the page: ask once. */
    private fun offer(src: String, page: String) {
        val direct = src.startsWith("http") && !src.startsWith("blob:")
        if (direct) media = src
        // ask only once per video page; after ✕ only the round ⬇ button stays
        if (pageAsked) return
        val key = if (direct) src.substringBefore('?') else page
        if (key.isEmpty() || key in asked) return
        asked += key; pageAsked = true
        val name = if (direct) URLUtil.guessFileName(src, null, null) else (web.title ?: page)
        val plainFile = direct && !Dl.social(pageUrl) && !isStream(src)
        ask("دایبەزێنم؟", name, video = !plainFile) { q, h -> downloadPage(if (direct) src else null, q, h) }
    }

    private fun downloadPage(direct: String?, q: String, hide: Boolean) {
        hideCard()
        // a plain file (not a stream) goes straight to the download manager; everything else goes through the engine
        val clean = direct?.let { cleanMedia(it) }
        if (clean != null && !isStream(clean) && !Dl.social(pageUrl)) { startDirect(clean, hide); return }
        val target = pageUrl.ifEmpty { direct ?: return }
        toast("⏳ دۆزینەوەی ڤیدیۆکە…")
        scope.launch {
            val info = runCatching { Ytd.info(target) }.getOrNull()
            // stories and other things the engine can't read: take the file the page itself is playing
            if (info == null && clean != null && !isStream(clean)) { startDirect(clean, hide); return@launch }
            val url = if (info != null) target else direct
            if (url == null) { toast("ڤیدیۆکە نەدۆزرایەوە — ئەگەر ستۆرییە، سەرەتا لێرە چوونەژوورەوە بکە و ستۆرییەکە لێ بدە"); return@launch }
            val title = info?.title ?: web.title ?: "ڤیدیۆ"
            // a stream seen on the page (pieces): let the engine join them, with the page as referer
            val go = { section: String ->
                val job = Ytd.start(applicationContext, url, q, title, if (info == null) pageUrl else "", section)
                AutoVault.mark(applicationContext, "j" + job.id, hide)
                toast(if (hide) "⬇ دەستی پێکرد · 🔒 دەشاردرێتەوە" else "⬇ دەستی پێکرد")
            }
            if (chosenCut) askCut(info?.duration ?: 0) { go(it) } else go("")
        }
    }

    private fun fmt(s: Int) = "%d:%02d".format(s / 60, s % 60)
    private fun parseT(t: String): Int? = runCatching {
        val p = t.trim().replace('٫', ':').replace('.', ':').split(':').map { it.trim().toInt() }
        when (p.size) { 1 -> p[0]; 2 -> p[0] * 60 + p[1]; 3 -> p[0] * 3600 + p[1] * 60 + p[2]; else -> null }
    }.getOrNull()

    /** Ask from / to (m:ss) for the part to download. */
    private fun askCut(duration: Int, done: (String) -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun field(hint: String, v: String) = EditText(this).apply { this.hint = hint; setText(v); inputType = android.text.InputType.TYPE_CLASS_DATETIME or android.text.InputType.TYPE_DATETIME_VARIATION_TIME; textDirection = View.TEXT_DIRECTION_LTR }
        val from = field("لە (0:00)", "0:00"); val to = field("بۆ (0:25)", if (duration > 0) fmt(minOf(duration, 25)) else "0:25")
        val len = TextView(this).apply { setPadding(0, dp(6), 0, 0) }
        fun upd() { val a = parseT(from.text.toString()); val b = parseT(to.text.toString()); len.text = if (a != null && b != null && b > a) "⏱ " + fmt(b - a) else "⚠️" }
        val w = object : android.text.TextWatcher { override fun afterTextChanged(e: android.text.Editable?) = upd(); override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} }
        from.addTextChangedListener(w); to.addTextChangedListener(w); upd()
        box.addView(TextView(this).apply { text = if (duration > 0) "درێژی ڤیدیۆ: " + fmt(duration) else "کات بنووسە (خولەک:چرکە)" })
        box.addView(from); box.addView(to); box.addView(len)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("✂️ کام بەش دابەزێت؟").setView(box)
            .setPositiveButton("⬇ دابەزێنە") { _, _ ->
                val a = parseT(from.text.toString()); val b = parseT(to.text.toString())
                if (a == null || b == null || b <= a) { toast("کاتەکان هەڵەن"); return@setPositiveButton }
                done("$a-$b")
            }.setNegativeButton("داخستن", null).show()
    }

    private fun isStream(u: String) = u.contains(".m3u8", true) || u.contains(".mpd", true)

    /** Facebook/Instagram players fetch pieces with byte ranges; ask for the whole file instead. */
    private fun cleanMedia(u: String): String = runCatching {
        val uri = android.net.Uri.parse(u)
        if (uri.getQueryParameter("bytestart") == null && uri.getQueryParameter("byteend") == null) return u
        val b = uri.buildUpon().clearQuery()
        uri.queryParameterNames.filter { it != "bytestart" && it != "byteend" }.forEach { k -> uri.getQueryParameters(k).forEach { b.appendQueryParameter(k, it) } }
        b.build().toString()
    }.getOrDefault(u)

    private fun startDirect(u: String, hide: Boolean) {
        var name = URLUtil.guessFileName(u, null, null)
        if (!name.contains('.') || name.endsWith(".bin")) name = "story_${System.currentTimeMillis()}.mp4"
        AutoVault.mark(applicationContext, "d" + Dl.start(applicationContext, Candidate(u, name, "", -1)), hide)
        toast(if (hide) "⬇ دەستی پێکرد · 🔒 دەشاردرێتەوە" else "⬇ دەستی پێکرد")
    }

    private fun ask(title: String, sub: String, video: Boolean = false, onGo: (String, Boolean) -> Unit) {
        cardSub.text = sub; cardTitle.text = "⬇  $title"
        chosenQ = Vault.quality(applicationContext).let { if (it == "ask") "best" else it }; chosenHide = false; chosenCut = false
        qLabel.visibility = if (video) View.VISIBLE else View.GONE; qRow.visibility = qLabel.visibility; cRow.visibility = qLabel.visibility
        paint()
        yes.setOnClickListener { hideCard(); onGo(chosenQ, chosenHide) }
        if (card.visibility != View.VISIBLE) {
            card.visibility = View.VISIBLE; card.translationY = dp(220).toFloat(); card.alpha = 0f
            card.animate().translationY(0f).alpha(1f).setDuration(420).setInterpolator(OvershootInterpolator(1.1f)).start()
        }
    }
    private fun hideCard() { card.animate().translationY(dp(220).toFloat()).alpha(0f).setDuration(220).withEndAction { card.visibility = View.GONE }.start() }
    private fun toast(m: String) = runOnUiThread { Toast.makeText(this, m, Toast.LENGTH_SHORT).show() }
}
