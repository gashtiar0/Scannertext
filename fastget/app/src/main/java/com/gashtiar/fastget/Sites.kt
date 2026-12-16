package com.gashtiar.fastget

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SCard = Color(0xFF181A22)
private val SCard2 = Color(0xFF22252F)
private val SRed = Color(0xFFE8344E)
private val SMuted = Color(0xFF9297A8)

private data class Site(val name: String, val url: String, val c1: Color, val c2: Color, val letter: String)

private val SITES = listOf(
    Site("Facebook", "https://m.facebook.com/watch", Color(0xFF1877F2), Color(0xFF0B4FB3), "f"),
    Site("Instagram", "https://www.instagram.com/", Color(0xFFF58529), Color(0xFFDD2A7B), "◎"),
    Site("TikTok", "https://www.tiktok.com/", Color(0xFF25F4EE), Color(0xFFFE2C55), "♪"),
    Site("YouTube", "https://m.youtube.com/", Color(0xFFFF0000), Color(0xFFB00000), "▶"),
    Site("X", "https://x.com/", Color(0xFF333333), Color(0xFF000000), "𝕏"),
    Site("Dailymotion", "https://www.dailymotion.com/", Color(0xFF0066DC), Color(0xFF00317A), "d"),
    Site("Vimeo", "https://vimeo.com/", Color(0xFF1AB7EA), Color(0xFF0E6E8E), "v"),
    Site("SoundCloud", "https://m.soundcloud.com/", Color(0xFFFF7700), Color(0xFFCC3300), "☁"),
    Site("Reddit", "https://www.reddit.com/", Color(0xFFFF4500), Color(0xFFB33000), "r"),
    Site("Pinterest", "https://www.pinterest.com/", Color(0xFFE60023), Color(0xFF8C0015), "P"),
    Site("Telegram", "https://web.telegram.org/", Color(0xFF2AABEE), Color(0xFF1A6E9C), "✈"),
    Site("Google", "https://www.google.com/", Color(0xFF4285F4), Color(0xFF34A853), "G"),
)

/** Does this address look like a single video/post page worth offering? */
fun looksLikeVideo(u: String): Boolean {
    if (!Dl.social(u)) return false
    val l = u.lowercase()
    return listOf("/reel", "/videos/", "/video/", "/watch", "/shorts/", "/p/", "/tv/", "/status/", "fb.watch", "youtu.be/",
        "/story", "/share/", "/clip", "/comments/", "soundcloud.com/", "vimeo.com/", "dailymotion.com/video").any { l.contains(it) } &&
        !l.endsWith("/watch") && !l.endsWith("/watch/") && !l.endsWith(".com/")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SitesTab(onStarted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<String?>(null) }
    var address by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<String?>(null) }        // url we are asking about
    var directAsk by remember { mutableStateOf<Candidate?>(null) }
    var declined by remember { mutableStateOf(setOf<String>()) }
    var picking by remember { mutableStateOf<Pair<String, Info>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }

    fun go(raw: String) {
        val t = raw.trim()
        open = if (t.startsWith("http")) t else if (t.contains('.') && !t.contains(' ')) "https://$t" else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
        web?.loadUrl(open!!)
    }
    fun offer(u: String) { if (looksLikeVideo(u) && u !in declined && ask != u) { ask = u } }

    fun download(u: String) {
        loading = true
        scope.launch {
            runCatching { Ytd.info(u) }.onSuccess { info ->
                val q = Vault.quality(ctx)
                if (q != "ask") { Ytd.start(ctx, u, q, info.title); Toast.makeText(ctx, "⬇ دەستی پێکرد", Toast.LENGTH_SHORT).show(); onStarted() }
                else picking = u to info
            }.onFailure { Toast.makeText(ctx, "ڤیدیۆکە نەدۆزرایەوە لەم پەڕەیەدا", Toast.LENGTH_LONG).show() }
            loading = false
        }
    }

    BackHandler(enabled = open != null) { if (canBack) web?.goBack() else { open = null; web?.destroy(); web = null } }

    if (open == null) {
        // ------------------------------------------------ start page: search bar + site tiles
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("گەڕان یان ناونیشانی ماڵپەڕ…") }, leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SRed) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (address.isNotBlank()) go(address) }), shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = SCard, unfocusedContainerColor = SCard, unfocusedBorderColor = Color.Transparent, focusedBorderColor = SRed))
            Spacer(Modifier.height(16.dp))
            Text("ماڵپەڕەکان", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("بچۆ ناو هەر ماڵپەڕێک — کاتێک ڤیدیۆیەک دەکەیتەوە، لێت دەپرسێت دایبەزێنێت یان نا.", color = SMuted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(GridCells.Fixed(4), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(SITES) { i, s ->
                    var shown by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { delay(40L * i); shown = true }
                    val sc by animateFloatAsState(if (shown) 1f else 0.4f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), label = "t")
                    val al by animateFloatAsState(if (shown) 1f else 0f, tween(300), label = "a")
                    Column(Modifier.scale(sc).clickable { go(s.url) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(62.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(s.c1.copy(alpha = al), s.c2.copy(alpha = al)))),
                            contentAlignment = Alignment.Center) { Text(s.letter, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black) }
                        Spacer(Modifier.height(5.dp))
                        Text(s.name, fontSize = 11.sp, maxLines = 1, color = Color.White.copy(alpha = al))
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ------------------------------------------------ browser bar
            Row(Modifier.fillMaxWidth().background(SCard).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { open = null; web?.destroy(); web = null }) { Icon(Icons.Rounded.Home, null, tint = SRed) }
                Text(current.removePrefix("https://").removePrefix("www."), Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(SCard2)
                    .padding(horizontal = 12.dp, vertical = 9.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = SMuted)
                IconButton(onClick = { web?.reload() }) { Icon(Icons.Rounded.Refresh, null) }
            }
            AnimatedVisibility(progress in 1..99) {
                LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth().height(3.dp), color = SRed, trackColor = Color.Transparent)
            }
            AndroidView(factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = true
                    settings.loadWithOverviewMode = true; settings.useWideViewPort = true
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = !r.url.scheme.orEmpty().startsWith("http")
                        override fun onPageStarted(v: WebView, url: String, f: Bitmap?) { current = url; canBack = v.canGoBack() }
                        override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) { current = url; canBack = v.canGoBack(); offer(url) }
                    }
                    webChromeClient = object : WebChromeClient() { override fun onProgressChanged(v: WebView, p: Int) { progress = p } }
                    setDownloadListener { url, _, cd, mime, len ->
                        directAsk = Candidate(url, URLUtil.guessFileName(url, cd, mime), mime ?: "", len)
                    }
                    loadUrl(open!!); web = this
                }
            }, modifier = Modifier.fillMaxSize())
        }

        // ------------------------------------------------ floating "download?" prompt
        AnimatedVisibility(ask != null || directAsk != null, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(Spring.DampingRatioMediumBouncy)) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Column(Modifier.padding(14.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFE8344E), Color(0xFF8B1E3F)))).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val pulse = rememberInfiniteTransition(label = "q").animateFloat(1f, 1.15f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "z")
                    Box(Modifier.size(44.dp).scale(pulse.value).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Download, null, tint = SRed)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("دایبەزێنم؟", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(directAsk?.name ?: "ئەم ڤیدیۆیە لەم پەڕەیەدا دۆزرایەوە", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { ask?.let { declined = declined + it }; ask = null; directAsk = null }, Modifier.weight(1f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White), shape = RoundedCornerShape(14.dp)) { Text("نەخێر", color = Color.White) }
                    Button(onClick = {
                        directAsk?.let { c -> runCatching { Dl.start(ctx, c) }; Toast.makeText(ctx, "⬇ دەستی پێکرد", Toast.LENGTH_SHORT).show(); directAsk = null; onStarted() }
                        ask?.let { u -> ask = null; download(u) }
                    }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SRed)) {
                        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = SRed) else Text("بەڵێ، دابەزێنە", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        // manual button, always there
        AnimatedVisibility(ask == null && directAsk == null && Dl.social(current), Modifier.align(Alignment.BottomEnd).padding(18.dp), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
            FloatingActionButton(onClick = { download(current) }, containerColor = SRed, contentColor = Color.White, shape = CircleShape) {
                if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp) else Icon(Icons.Rounded.Download, null)
            }
        }
    }

    picking?.let { (u, info) ->
        AlertDialog(onDismissRequest = { picking = null }, containerColor = SCard, title = { Text(info.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp) },
            text = {
                Column {
                    listOf("best" to "🎬 باشترین کوالیتی (تا 1080p)", "480" to "📱 480p (بچووک)", "audio" to "🎵 تەنها دەنگ — MP3").forEach { (k, l) ->
                        Text(l, Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(SCard2)
                            .clickable { Ytd.start(ctx, u, k, info.title); picking = null; Toast.makeText(ctx, "⬇ دەستی پێکرد", Toast.LENGTH_SHORT).show(); onStarted() }.padding(14.dp))
                    }
                }
            }, confirmButton = { TextButton(onClick = { picking = null }) { Text("داخستن", color = SRed) } })
    }
}
