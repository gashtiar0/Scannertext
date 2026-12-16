package com.gashtiar.fastget

import android.Manifest
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF0E0F14)
private val Card = Color(0xFF181A22)
private val Card2 = Color(0xFF22252F)
private val Red = Color(0xFFE8344E)
private val Text1 = Color(0xFFF2F3F7)
private val Muted = Color(0xFF9297A8)
private val Green = Color(0xFF34D399)

class MainActivity : ComponentActivity() {
    private val shared = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        take(intent)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        if (Build.VERSION.SDK_INT <= 28) requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 2)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Red, background = Bg, surface = Card, onSurface = Text1)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(color = Bg, contentColor = Text1, modifier = Modifier.fillMaxSize()) { App(shared) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }

    private fun take(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { shared.value = it }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("داگرتن", Icons.Rounded.Download), List("داگیراوەکان", Icons.Rounded.FolderOpen), Settings("ڕێکخستن", Icons.Rounded.Settings)
}

@Composable
private fun App(shared: MutableState<String>) {
    var tab by remember { mutableStateOf(Tab.Home) }
    LaunchedEffect(shared.value) { if (shared.value.isNotBlank()) tab = Tab.Home }
    Scaffold(
        containerColor = Bg,
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Red), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Bolt, null, tint = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("داگری خێرا", fontWeight = FontWeight.Bold, fontSize = 21.sp)
                    Text("بێ ڕیکلام · بێبەرامبەر", color = Muted, fontSize = 11.sp)
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Card, tonalElevation = 0.dp) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(tab == t, { tab = t }, { Icon(t.icon, null) }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Red, selectedIconColor = Color.White, selectedTextColor = Red,
                            unselectedIconColor = Muted, unselectedTextColor = Muted))
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.Home -> HomeTab(shared) { tab = Tab.List }
                Tab.List -> ListTab()
                Tab.Settings -> SettingsTab()
            }
        }
    }
}

// ---------------------------------------------------------------- home: paste a link, pick what to download

@Composable
private fun HomeTab(shared: MutableState<String>, onStarted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Candidate>?>(null) }
    var error by remember { mutableStateOf("") }
    var vinfo by remember { mutableStateOf<Info?>(null) }
    var vurl by remember { mutableStateOf("") }

    fun check(raw: String) {
        val u = Dl.normalize(raw); link = u; found = null; error = ""; vinfo = null
        if (Dl.blocked(u)) { error = "ئەم ماڵپەڕە پارێزراوە (DRM) و ناتوانرێت دابگیرێت."; return }
        busy = true
        scope.launch {
            suspend fun viaEngine(): Boolean = runCatching { vinfo = Ytd.info(u); vurl = u; true }.getOrElse { false }
            try {
                if (Dl.social(u)) {
                    if (!viaEngine()) error = "ڤیدیۆکە نەدۆزرایەوە — دڵنیابە لینکەکە گشتییە (Public) و ئینتەرنێت هەیە."
                } else {
                    val r = runCatching { withContext(Dispatchers.IO) { Dl.resolve(u) } }.getOrDefault(emptyList())
                    val pageOnly = r.isEmpty() || r.all { it.mime.contains("html") }
                    if (!pageOnly) found = r
                    else if (!viaEngine()) error = "هیچ ڤیدیۆ، دەنگ یان فایلێک لەم لینکەدا نەدۆزرایەوە."
                }
            } catch (e: Exception) { error = "نەکرایەوە: ${e.message ?: "هەڵە"}" }
            busy = false
        }
    }
    LaunchedEffect(shared.value) { if (shared.value.isNotBlank()) { check(shared.value); shared.value = "" } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFE8344E), Color(0xFF8B1E3F)))).padding(20.dp)
        ) {
            Column {
                Text("لینکەکە دابنێ ⚡", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("فایل، ڤیدیۆ یان دەنگ لە هەر لینکێکی ڕاستەوخۆ یان ماڵپەڕێک کە ڕێگە دەدات.", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("https://…", color = Color.White.copy(alpha = 0.6f)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White, unfocusedBorderColor = Color.White.copy(alpha = 0.5f), cursorColor = Color.White,
                        focusedContainerColor = Color.Black.copy(alpha = 0.15f), unfocusedContainerColor = Color.Black.copy(alpha = 0.15f)))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        val t = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        if (t.isBlank()) Toast.makeText(ctx, "هیچ لینکێک کۆپی نەکراوە", Toast.LENGTH_SHORT).show() else check(t)
                    }, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color.White)) {
                        Icon(Icons.Rounded.ContentPaste, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text("Paste", color = Color.White)
                    }
                    Button(onClick = { if (link.isNotBlank()) check(link) }, enabled = !busy, modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Red)) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Red)
                        else { Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(6.dp)); Text("دۆزینەوە", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (error.isNotEmpty()) Text(error, color = Color(0xFFFFB4B4), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp))
        vinfo?.let { v ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Movie, null, tint = Red, modifier = Modifier.size(34.dp)); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.title, maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                        if (v.duration > 0) Text("%d:%02d".format(v.duration / 60, v.duration % 60), color = Muted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                listOf(Triple("best", "🎬 ڤیدیۆ — باشترین کوالیتی (تا 1080p)", Icons.Rounded.HighQuality),
                    Triple("480", "📱 ڤیدیۆ — 480p (بچووک)", Icons.Rounded.Movie),
                    Triple("audio", "🎵 تەنها دەنگ — MP3", Icons.Rounded.MusicNote)).forEach { (k, label, ic) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(Card2)
                        .clickable { Ytd.start(ctx, vurl, k, v.title); Toast.makeText(ctx, "⬇ دەستی پێکرد", Toast.LENGTH_SHORT).show(); vinfo = null; onStarted() }
                        .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(ic, null, tint = Red); Spacer(Modifier.width(10.dp)); Text(label, Modifier.weight(1f)); Icon(Icons.Rounded.Download, null, tint = Green)
                    }
                }
            }
        }
        found?.let { list ->
            Text("${list.size} شت دۆزرایەوە — کرتە لەسەر ئەوە بکە کە دەتەوێت:", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
            list.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(Card)
                        .clickable {
                            runCatching { Dl.start(ctx, c) }.onSuccess {
                                Toast.makeText(ctx, "⬇ دەستی پێکرد: ${c.name}", Toast.LENGTH_SHORT).show(); onStarted()
                            }.onFailure { Toast.makeText(ctx, "دەستی پێ نەکرد: ${it.message}", Toast.LENGTH_LONG).show() }
                        }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Card2), contentAlignment = Alignment.Center) {
                        Icon(iconFor(c.mime, c.name), null, tint = Red)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(listOf(c.mime.ifEmpty { "فایل" }, Dl.sizeText(c.size)).joinToString(" · "), color = Muted, fontSize = 12.sp)
                    }
                    Icon(Icons.Rounded.Download, null, tint = Green)
                }
            }
        }
        if (found == null && vinfo == null && error.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Tip(Icons.Rounded.Public, "فەیسبووک، ئینستاگرام، تیکتۆک، یوتیوب، X و 1000+ ماڵپەڕی تر.")
            Tip(Icons.Rounded.Share, "لە هەر ئەپێک لینکێک «Share» بکە بۆ «داگری خێرا» — خۆی دەیدۆزێتەوە.")
            Tip(Icons.Rounded.PlayCircle, "ڤیدیۆ و دەنگەکان لە ناو ئەپەکەدا لێ دەدرێن.")
            Tip(Icons.Rounded.Folder, "فایلەکان لە بوخچەی Download/FastGet دا پاشەکەوت دەکرێن.")
        }
    }
}

@Composable
private fun Tip(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Red); Spacer(Modifier.width(12.dp)); Text(text, fontSize = 13.sp, color = Text1.copy(alpha = 0.9f))
    }
}

private fun iconFor(mime: String, name: String): ImageVector = when {
    mime.startsWith("video") || Regex("""\.(mp4|webm|mkv|mov|3gp|m4v)$""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> Icons.Rounded.Movie
    mime.startsWith("audio") || Regex("""\.(mp3|m4a|aac|ogg|opus|wav|flac)$""", RegexOption.IGNORE_CASE).containsMatchIn(name) -> Icons.Rounded.MusicNote
    mime.startsWith("image") -> Icons.Rounded.Image
    mime.contains("pdf") || name.endsWith(".pdf", true) -> Icons.Rounded.PictureAsPdf
    name.endsWith(".apk", true) -> Icons.Rounded.Android
    else -> Icons.Rounded.InsertDriveFile
}

// ---------------------------------------------------------------- downloads list

@Composable
private fun ListTab() {
    val ctx = LocalContext.current
    Dl.changed.intValue
    val items = remember(Dl.changed.intValue) { Dl.items(ctx) }
    var states by remember { mutableStateOf<Map<Long, State>>(emptyMap()) }
    LaunchedEffect(items) {
        while (true) {
            states = withContext(Dispatchers.IO) { Dl.states(ctx, items.map { it.id }) }
            delay(if (states.values.any { it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING }) 700 else 2500)
        }
    }
    if (items.isEmpty() && Ytd.jobs.isEmpty()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.CloudDownload, null, tint = Muted, modifier = Modifier.size(64.dp))
            Text("هێشتا هیچ شتێکت دانەگرتووە", color = Muted)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(Ytd.jobs.toList(), key = { "j" + it.id }) { j -> JobRow(j) }
        items(items, key = { it.id }) { it -> DownloadRow(it, states[it.id]) }
    }
}

@Composable
private fun DownloadRow(it: Item, s: State?) {
    val ctx = LocalContext.current
    val status = s?.status ?: -1
    val done = status == DownloadManager.STATUS_SUCCESSFUL
    val failed = status == DownloadManager.STATUS_FAILED || s == null
    val mime = s?.mime.orEmpty()
    val media = mime.startsWith("video") || mime.startsWith("audio") || iconFor(mime, it.title) in listOf(Icons.Rounded.Movie, Icons.Rounded.MusicNote)
    fun openIt() {
        val u = Dl.uri(ctx, it.id) ?: return
        if (media) ctx.startActivity(Intent(ctx, PlayerActivity::class.java).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, mime.ifEmpty { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { Toast.makeText(ctx, "هیچ ئەپێک ئەم فایلە ناکاتەوە", Toast.LENGTH_SHORT).show() }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).clickable(enabled = done) { openIt() }.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(Card2), contentAlignment = Alignment.Center) {
                Icon(iconFor(mime, it.title), null, tint = if (done) Green else Red)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(it.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                val line = when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> "✓ تەواو · ${Dl.sizeText(s!!.total)}"
                    DownloadManager.STATUS_RUNNING -> "${Dl.sizeText(s!!.done)} / ${Dl.sizeText(s.total)}"
                    DownloadManager.STATUS_PENDING -> "چاوەڕێیە…"
                    DownloadManager.STATUS_PAUSED -> "ڕاگیراوە — چاوەڕێی ئینتەرنێت" + (if (s!!.reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI) " (Wi‑Fi)" else "")
                    DownloadManager.STATUS_FAILED -> "❌ سەرنەکەوت (${s!!.reason})"
                    else -> "سڕاوەتەوە"
                }
                Text(line, color = if (done) Green else Muted, fontSize = 12.sp)
            }
        }
        if (s != null && (status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_PAUSED)) {
            Spacer(Modifier.height(10.dp))
            val p = if (s.total > 0) s.done.toFloat() / s.total else 0f
            if (s.total > 0) LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = Red, trackColor = Card2)
            else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = Red, trackColor = Card2)
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (done) {
                SmallBtn(if (media) Icons.Rounded.PlayArrow else Icons.Rounded.OpenInNew, if (media) "لێدان" else "کردنەوە") { openIt() }
                SmallBtn(Icons.Rounded.Share, "ناردن") {
                    Dl.uri(ctx, it.id)?.let { u -> ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime.ifEmpty { "*/*" })
                        .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
                }
            }
            if (failed && status != -1) SmallBtn(Icons.Rounded.Refresh, "دووبارە") { Dl.retry(ctx, it) }
            Spacer(Modifier.weight(1f))
            SmallBtn(Icons.Rounded.DeleteOutline, if (done) "سڕینەوە" else "هەڵوەشاندنەوە") { Dl.remove(ctx, it.id) }
        }
    }
}

@Composable
private fun JobRow(j: Job) {
    val ctx = LocalContext.current
    val st = j.status.value
    fun openIt() { j.uri?.let { u -> ctx.startActivity(Intent(ctx, PlayerActivity::class.java).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).clickable(enabled = st == 1) { openIt() }.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(Card2), contentAlignment = Alignment.Center) {
                Icon(if (j.kind == "audio") Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, tint = if (st == 1) Green else Red)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(j.title.value, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(j.line.value, color = if (st == 1) Green else if (st == 2) Color(0xFFFFB4B4) else Muted, fontSize = 12.sp)
            }
        }
        if (st == 0) {
            Spacer(Modifier.height(10.dp))
            if (j.progress.value > 0f) LinearProgressIndicator(progress = { j.progress.value }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = Red, trackColor = Card2)
            else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = Red, trackColor = Card2)
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (st == 1) {
                SmallBtn(Icons.Rounded.PlayArrow, "لێدان") { openIt() }
                SmallBtn(Icons.Rounded.Share, "ناردن") {
                    j.uri?.let { u -> ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(j.mime.ifEmpty { "*/*" })
                        .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
                }
            }
            if (st == 2) SmallBtn(Icons.Rounded.Refresh, "دووبارە") { Ytd.retry(ctx, j) }
            Spacer(Modifier.weight(1f))
            SmallBtn(Icons.Rounded.DeleteOutline, if (st == 0) "هەڵوەشاندنەوە" else "لابردن") { Ytd.cancel(j) }
        }
    }
}

@Composable
private fun SmallBtn(icon: ImageVector, text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Icon(icon, null, tint = Red, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(text, color = Text1, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------- settings

@Composable
private fun SettingsTab() {
    val ctx = LocalContext.current
    Dl.changed.intValue
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Wifi, null, tint = Red); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("تەنها بە Wi‑Fi دابگرە", fontWeight = FontWeight.Medium); Text("بۆ ئەوەی ئینتەرنێتی مۆبایلەکەت تەواو نەبێت", color = Muted, fontSize = 12.sp) }
            Switch(Dl.wifiOnly(ctx), { Dl.setWifiOnly(ctx, it) }, colors = SwitchDefaults.colors(checkedTrackColor = Red))
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).clickable {
            runCatching { ctx.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
        }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Folder, null, tint = Red); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("بوخچەی داگرتنەکان", fontWeight = FontWeight.Medium); Text("Download/FastGet", color = Muted, fontSize = 12.sp) }
            Icon(Icons.Rounded.ChevronLeft, null, tint = Muted)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(16.dp)) {
            Text("دەربارە", fontWeight = FontWeight.Bold, color = Red)
            Spacer(Modifier.height(6.dp))
            listOf("✓ هیچ ڕیکلامێک نییە", "✓ بێبەرامبەرە بۆ هەمیشە", "✓ هیچ زانیارییەکت کۆ ناکاتەوە", "✓ هەرگیز ناچارت ناکات نوێی بکەیتەوە",
                "⚙️ بزوێنەری داگرتن: yt-dlp ${Ytd.engine.value}", "ℹ️ تەنها شتێک دابگرە کە مافی خۆتە یان ڕێگەپێدراوە.").forEach {
                Text(it, fontSize = 13.sp, modifier = Modifier.padding(vertical = 3.dp))
            }
        }
    }
}
