package com.gashtiar.ahmadburhan

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NativeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ListenerService.start(this)
        setContent { AppTheme { Root() } }
    }
}

private enum class Page { Posts, Telegram, Owner, About }

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var page by rememberSaveable { mutableStateOf(Page.Posts) }
    var askPin by remember { mutableStateOf(false) }
    var askKey by remember { mutableStateOf(false) }
    Store.version.intValue
    BackHandler(page != Page.Posts || drawer.isOpen) {
        if (drawer.isOpen) scope.launch { drawer.close() } else page = Page.Posts
    }
    fun go(p: Page) { scope.launch { drawer.close() }; if (p == Page.Owner) askPin = true else page = p }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet(drawerContainerColor = C.Night, drawerContentColor = C.Text, modifier = Modifier.width(300.dp)) {
            DrawerContent(page, onGo = ::go)
        }
    }) {
        Scaffold(
            containerColor = C.Navy,
            topBar = { TopBar(onMenu = { scope.launch { drawer.open() } }, onBell = { page = Page.Posts; Posts.markAllRead() }) },
            bottomBar = { if (page == Page.Posts || page == Page.Telegram) BottomTabs(page) { page = it } }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (page) {
                    Page.Posts -> PostsTab()
                    Page.Telegram -> TelegramTab()
                    Page.Owner -> OwnerPage(onExit = { page = Page.Posts })
                    Page.About -> AboutPage()
                }
            }
        }
    }

    if (askPin) PinDialog(onDismiss = { askPin = false }) {
        askPin = false
        if (Posts.isOwner) page = Page.Owner else askKey = true
    }
    if (askKey) OwnerKeyDialog(onDismiss = { askKey = false }) { askKey = false; page = Page.Owner }
}

// ---------------------------------------------------------------- top / bottom bars

@Composable
private fun TopBar(onMenu: () -> Unit, onBell: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(C.headerBrush).statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenu) { Icon(Icons.Rounded.Menu, "مینیو", tint = C.Gold) }
        Avatar(38.dp, 2.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("ئەحمەد بورهان", color = C.Text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("بانگخواز · پۆست و وانەکان", color = C.Muted, fontSize = 11.sp)
        }
        val unread = Posts.unread()
        Box {
            IconButton(onClick = onBell) {
                Icon(if (unread > 0) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications, "پۆستە نوێکان", tint = C.Gold)
            }
            if (unread > 0) Text(unread.toString(), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape).background(C.Red).padding(horizontal = 5.dp, vertical = 1.dp))
        }
    }
}

@Composable
private fun BottomTabs(page: Page, onPick: (Page) -> Unit) {
    NavigationBar(containerColor = C.Night, tonalElevation = 0.dp) {
        val colors = NavigationBarItemDefaults.colors(selectedIconColor = C.Night, indicatorColor = C.Gold,
            selectedTextColor = C.Gold, unselectedIconColor = C.Muted, unselectedTextColor = C.Muted)
        NavigationBarItem(page == Page.Posts, { onPick(Page.Posts) }, { Icon(Icons.Rounded.Campaign, null) },
            label = { Text("پۆستەکان", fontWeight = FontWeight.Bold) }, colors = colors)
        NavigationBarItem(page == Page.Telegram, { onPick(Page.Telegram) }, { Icon(Icons.Rounded.Forum, null) },
            label = { Text("تێلیگرام", fontWeight = FontWeight.Bold) }, colors = colors)
    }
}

// ---------------------------------------------------------------- drawer

@Composable
private fun DrawerContent(page: Page, onGo: (Page) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(250.dp)) {
            Image(painterResource(R.drawable.ahmad), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Night.copy(alpha = 0.55f), C.Night))))
            Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                Text("ئەحمەد بورهان", color = C.Gold, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("أحمد برهان · بانگخواز", color = C.Text.copy(alpha = 0.85f), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        DrawerItem(Icons.Rounded.Campaign, "پۆستەکان", page == Page.Posts) { onGo(Page.Posts) }
        DrawerItem(Icons.Rounded.Forum, "پۆستەکانی تێلیگرام", page == Page.Telegram) { onGo(Page.Telegram) }
        DrawerItem(Icons.AutoMirrored.Rounded.Send, "کەناڵی تێلیگرام", false, tint = C.Blue) { openLink(ctx, TELEGRAM_URL) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp), color = C.Gold.copy(alpha = 0.15f))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsActive, null, tint = C.Gold)
            Spacer(Modifier.width(14.dp))
            Text("پۆست یەکسەر بێتە سەر شاشە", Modifier.weight(1f), fontSize = 14.sp)
            Switch(Store.bool("live", true), { Store.put("live", it); if (it) ListenerService.start(ctx) else ListenerService.stop(ctx) },
                colors = SwitchDefaults.colors(checkedThumbColor = C.Night, checkedTrackColor = C.Gold))
        }
        if (!Settings.canDrawOverlays(ctx)) DrawerItem(Icons.Rounded.Layers, "ڕێگەدان: پیشاندان لەسەر ئەپەکانی تر", false, tint = C.Red) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp), color = C.Gold.copy(alpha = 0.15f))
        DrawerItem(Icons.Rounded.AccountCircle, "پرۆفایلی خاوەن", page == Page.Owner) { onGo(Page.Owner) }
        DrawerItem(Icons.Rounded.Info, "دەربارە", page == Page.About) { onGo(Page.About) }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DrawerItem(icon: ImageVector, text: String, selected: Boolean, tint: Color = C.Gold, onClick: () -> Unit) {
    NavigationDrawerItem(
        icon = { Icon(icon, null, tint = if (selected) C.Night else tint) },
        label = { Text(text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        selected = selected, onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = C.Gold, selectedTextColor = C.Night,
            unselectedContainerColor = Color.Transparent, unselectedTextColor = C.Text),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
    )
}

// ---------------------------------------------------------------- posts tab

@Composable
private fun PostsTab() {
    val ctx = LocalContext.current
    val posts = Posts.all()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!Settings.canDrawOverlays(ctx)) item {
            Column(Modifier.fillMaxWidth().clip(cardShape()).background(C.Red.copy(alpha = 0.18f)).border(1.dp, C.Red.copy(alpha = 0.5f), cardShape()).padding(14.dp)) {
                Text("بۆ ئەوەی پۆستە نوێکان یەکسەر لەسەر شاشەت دەربکەون، ڕێگە بدە بە «پیشاندان لەسەر ئەپەکانی تر».", fontSize = 14.sp)
                TextButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))) }) {
                    Text("ڕێگەدان", color = C.Gold, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (posts.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(110.dp)
                Spacer(Modifier.height(16.dp))
                Text("بەخێربێیت 🤍", color = C.Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("هەر کاتێک کاک ئەحمەد پۆستێک بڵاو بکاتەوە، یەکسەر لەسەر شاشەت دەردەکەوێت و لێرەش دەمێنێتەوە.",
                    color = C.Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
            }
        }
        items(posts, key = { it.id }) { p -> PostCard(p) }
    }
}

@Composable
private fun PostCard(p: Post) {
    val ctx = LocalContext.current
    val read = Posts.isRead(p.id)
    Column(
        Modifier.fillMaxWidth().clip(cardShape()).background(C.Card)
            .border(1.dp, if (read) Color.Transparent else C.Gold.copy(alpha = 0.6f), cardShape())
            .clickable { ctx.startActivity(Intent(ctx, PostActivity::class.java).putExtra("id", p.id)) }
    ) {
        Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(36.dp, 2.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("ئەحمەد بورهان", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(timeText(p.time), color = C.Muted, fontSize = 11.sp)
            }
            if (!read) Text("نوێ", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(C.Red).padding(horizontal = 9.dp, vertical = 2.dp))
        }
        if (p.title.isNotBlank()) Text(p.title, color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
        if (p.body.isNotBlank()) Text(p.body, fontSize = 15.sp, lineHeight = 26.sp, maxLines = 6, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp))
        if (p.hasImage) NetImage(Posts.imageFile(ctx, p.id).path, Modifier.padding(top = 10.dp).fillMaxWidth().height(220.dp))
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p.link.isNotBlank()) TextButton(onClick = { openLink(ctx, p.link) }) {
                Icon(if (isVideo(p.link)) Icons.Rounded.PlayCircle else Icons.Rounded.Link, null, tint = C.Blue)
                Spacer(Modifier.width(6.dp)); Text(if (isVideo(p.link)) "سەیرکردنی ڤیدیۆکە" else "کردنەوەی لینکەکە", color = C.Blue)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, listOf(p.title, p.body, p.link).filter { it.isNotBlank() }.joinToString("\n\n")), null))
            }) { Icon(Icons.Rounded.Share, "ناردن", tint = C.Muted) }
        }
    }
}

// ---------------------------------------------------------------- telegram tab

@Composable
private fun TelegramTab() {
    val ctx = LocalContext.current
    var posts by remember { mutableStateOf<List<TgPost>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) {
        failed = false
        try { posts = withContext(Dispatchers.IO) { TgFeed.load() } } catch (_: Exception) { failed = true }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().clip(cardShape()).background(Brush.horizontalGradient(listOf(C.Blue, Color(0xFF1C7FC0))))
                    .clickable { openLink(ctx, TELEGRAM_URL) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, null, tint = Color.White, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("کەناڵی تێلیگرامی کاک ئەحمەد", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("t.me/$TELEGRAM · کرتە بکە بۆ بەشداربوون", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
                Icon(Icons.Rounded.OpenInNew, null, tint = Color.White)
            }
        }
        when {
            failed && posts == null -> item {
                Column(Modifier.fillMaxWidth().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🌐 پۆستەکان نەهێنران. ئینتەرنێت بپشکنە.", color = C.Muted, textAlign = TextAlign.Center)
                    TextButton(onClick = { reload++ }) { Text("هەوڵدانەوە", color = C.Gold) }
                }
            }
            posts == null -> item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Gold) } }
            else -> {
                items(posts!!, key = { it.id }) { p -> TgCard(p) }
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (loadingMore) CircularProgressIndicator(Modifier.size(24.dp), color = C.Gold)
                        else OutlinedButton(onClick = {
                            loadingMore = true
                            scope.launch {
                                val more = try { withContext(Dispatchers.IO) { TgFeed.load(before = posts!!.last().id) } } catch (_: Exception) { emptyList() }
                                posts = (posts!! + more).distinctBy { it.id }
                                loadingMore = false
                            }
                        }) { Text("پۆستی کۆنتر", color = C.Gold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TgCard(p: TgPost) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(cardShape()).background(C.Card).clickable { openLink(ctx, p.url) }) {
        if (p.image.isNotEmpty()) NetImage(p.image, Modifier.fillMaxWidth().height(210.dp))
        if (p.text.isNotEmpty()) Text(p.text, fontSize = 15.sp, lineHeight = 26.sp, maxLines = 8, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp))
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Visibility, null, tint = C.Muted, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp)); Text(p.views, color = C.Muted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(p.time.take(10).replace('-', '/'), color = C.Muted, fontSize = 12.sp)
            Spacer(Modifier.width(10.dp))
            Text("بینین لە تێلیگرام ›", color = C.Blue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------------------------------------------------------- owner (password protected)

@Composable
private fun PinDialog(onDismiss: () -> Unit, onOk: () -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Card,
        icon = { Icon(Icons.Rounded.Lock, null, tint = C.Gold) },
        title = { Text("تەنها خاوەنی ئەپەکە") },
        text = {
            OutlinedTextField(pin, { pin = it.take(12) }, singleLine = true, label = { Text("کۆدی نهێنی") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        },
        confirmButton = { TextButton(onClick = {
            if (Posts.checkPin(pin)) onOk() else { Toast.makeText(ctx, "❌ کۆدەکە هەڵەیە", Toast.LENGTH_LONG).show(); onDismiss() }
        }) { Text("چوونەژوورەوە", color = C.Gold, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("پاشگەزبوونەوە", color = C.Muted) } }
    )
}

@Composable
private fun OwnerKeyDialog(onDismiss: () -> Unit, onOk: () -> Unit) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Card,
        title = { Text("کۆدی خاوەن (تەنها یەکجار)") },
        text = {
            Column {
                Text("ناوەڕۆکی فایلی «کۆدی خاوەن» لێرە دابنێ. پاشان ئەم مۆبایلە دەتوانێت پۆست بۆ هەمووان بنێرێت.", fontSize = 13.sp, color = C.Muted)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(key, { key = cleanKey(it) }, singleLine = true, label = { Text("کۆدی خاوەن") })
                Spacer(Modifier.height(8.dp))
                // one tap: take the code straight from the clipboard (avoids keyboard/copy problems)
                Button(onClick = {
                    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                    key = cleanKey(cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: "")
                    if (key.isEmpty()) Toast.makeText(ctx, "سەرەتا کۆدەکە کۆپی بکە", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.CardHi, contentColor = C.Gold)) {
                    Icon(Icons.Rounded.ContentPaste, null); Spacer(Modifier.width(6.dp)); Text("دانانی کۆدی کۆپیکراو")
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            val k = cleanKey(key)
            if (Posts.isValidOwnerKey(k)) { Store.put("adminKey", k); onOk() }
            else Toast.makeText(ctx, if (k.length < 100) "ئەمە کۆدی خاوەن نییە — کۆدە درێژەکە (دەست پێ دەکات بە MIGHAgEA) دابنێ" else "کۆدەکە هەڵەیە", Toast.LENGTH_LONG).show()
        }) { Text("پاشەکەوت", color = C.Gold, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("پاشگەزبوونەوە", color = C.Muted) } }
    )
}

@Composable
private fun OwnerPage(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<ByteArray?>(null) }
    var sound by remember { mutableStateOf(Store.str("sound", "alarm")) }
    var sending by remember { mutableStateOf(false) }
    var soundBusy by remember { mutableStateOf(false) }
    val ownSound = Posts.customSound(ctx)
    DisposableEffect(Unit) { onDispose { Sounds.stop() } }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { image = withContext(Dispatchers.IO) { Images.toJpeg(ctx, uri) } }
    }
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        soundBusy = true
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                try {
                    var name = "sound.mp3"; var size = 0L
                    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                            c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                        }
                    }
                    if (size > 14L * 1024 * 1024) return@withContext "فایلەکە زۆر گەورەیە (دەبێت لە ١٤ مێگابایت کەمتر بێت)"
                    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    Posts.sendSound(bytes, name)
                    ownSound.writeBytes(bytes)
                    null
                } catch (e: Exception) { e.message ?: "هەڵە" }
            }
            soundBusy = false
            if (err == null) { sound = "custom"; Store.put("sound", "custom"); Toast.makeText(ctx, "✓ دەنگەکەت نێردرا بۆ هەمووان", Toast.LENGTH_LONG).show() }
            else Toast.makeText(ctx, "نەنێردرا: $err", Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(64.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("پرۆفایلی خاوەن", color = C.Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("لێرەوە پۆست بۆ هەموو بەکارهێنەران دەنێریت", color = C.Muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(16.dp))

        Section("📝 پۆستی نوێ") {
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("سەردێڕ (ئارەزوومەندانە)") })
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(body, { body = it.take(2500) }, Modifier.fillMaxWidth().heightIn(min = 130.dp), label = { Text("دەقی پۆستەکە") })
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(link, { link = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("لینک (ئارەزوومەندانە) — یوتیوب، تێلیگرام…") }, leadingIcon = { Icon(Icons.Rounded.Link, null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Spacer(Modifier.height(10.dp))
            if (image != null) {
                val bmp = remember(image) { android.graphics.BitmapFactory.decodeByteArray(image, 0, image!!.size)?.asImageBitmap() }
                Box {
                    bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp))) }
                    IconButton(onClick = { image = null }, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(C.Night.copy(alpha = 0.7f))) {
                        Icon(Icons.Rounded.Close, "لابردن", tint = Color.White)
                    }
                }
            } else OutlinedButton(onClick = { pickImage.launch("image/*") }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Rounded.AddPhotoAlternate, null, tint = C.Gold); Spacer(Modifier.width(8.dp)); Text("زیادکردنی وێنە", color = C.Gold)
            }
        }

        Section("🔊 دەنگی پۆست لەسەر مۆبایلی خەڵک") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Sounds.CHOICES.forEach { (k, l) ->
                    FilterChip(sound == k, {
                        if (k == "custom" && !ownSound.exists()) { Toast.makeText(ctx, "سەرەتا فایلی دەنگەکەت هەڵبژێرە", Toast.LENGTH_SHORT).show(); return@FilterChip }
                        sound = k; Store.put("sound", k)
                    }, { Text(l) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = C.Gold, selectedLabelColor = C.Night))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Sounds.play(ctx, sound) }, shape = RoundedCornerShape(12.dp)) { Text("▶ گوێگرتن", color = C.Text) }
                OutlinedButton(onClick = { Sounds.stop() }, shape = RoundedCornerShape(12.dp)) { Text("■", color = C.Text) }
                OutlinedButton(enabled = !soundBusy, onClick = { pickSound.launch("audio/*") }, shape = RoundedCornerShape(12.dp)) {
                    if (soundBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("🎵 دەنگی خۆم", color = C.Gold)
                }
            }
            Text("«دەنگی خۆم»: فایلێکی دەنگی هەڵدەبژێریت و یەکجار بۆ هەمووان دەنێردرێت؛ پاشان هەر پۆستێک بەو دەنگە لێ دەدات.",
                color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }

        Spacer(Modifier.height(6.dp))
        Button(
            enabled = !sending && (body.isNotBlank() || title.isNotBlank() || image != null),
            onClick = {
                sending = true
                scope.launch {
                    val err = withContext(Dispatchers.IO) {
                        try { Posts.send(title.trim(), body.trim(), fixLink(link), sound, image); null } catch (e: Exception) { e.message ?: "هەڵە" }
                    }
                    sending = false
                    if (err == null) { title = ""; body = ""; link = ""; image = null; Toast.makeText(ctx, "✓ نێردرا بۆ هەمووان", Toast.LENGTH_LONG).show() }
                    else Toast.makeText(ctx, "نەنێردرا: $err — ئینتەرنێت بپشکنە", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.Gold, contentColor = C.Night)
        ) {
            if (sending) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = C.Night)
            else { Icon(Icons.AutoMirrored.Rounded.Send, null); Spacer(Modifier.width(8.dp)); Text("ناردن بۆ هەمووان", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
        }
        Spacer(Modifier.height(18.dp))
        TextButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) { Text("🔒 دەرچوون لە پرۆفایل", color = C.Muted) }
        TextButton(onClick = { Store.put("adminKey", ""); onExit() }, modifier = Modifier.fillMaxWidth()) {
            Text("سڕینەوەی کۆدی خاوەن لەم مۆبایلە", color = C.Red.copy(alpha = 0.8f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(cardShape()).background(C.Card).padding(14.dp)) {
        Text(title, color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
        content()
    }
}

// ---------------------------------------------------------------- about

@Composable
private fun AboutPage() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(150.dp, 4.dp)
        Spacer(Modifier.height(16.dp))
        Text("ئەحمەد بورهان", color = C.Gold, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("أحمد برهان", color = C.Text, fontSize = 18.sp)
        Text("بانگخواز", color = C.Muted, fontSize = 14.sp)
        Spacer(Modifier.height(20.dp))
        Text("ئەم ئەپە بۆ ئەوەیە هەر پۆست و وانەیەکی نوێی کاک ئەحمەد یەکسەر بگاتە دەستت.",
            textAlign = TextAlign.Center, color = C.Text.copy(alpha = 0.9f), lineHeight = 26.sp)
        Spacer(Modifier.height(20.dp))
        Button(onClick = { openLink(ctx, TELEGRAM_URL) }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.Blue, contentColor = Color.White)) {
            Icon(Icons.AutoMirrored.Rounded.Send, null); Spacer(Modifier.width(8.dp)); Text("کەناڵی تێلیگرام", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "ئەپی ئەحمەد بورهان: https://github.com/gashtiar0/Scannertext/releases"), null))
        }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Rounded.Share, null, tint = C.Gold); Spacer(Modifier.width(8.dp)); Text("ناردنی ئەپەکە بۆ هاوڕێکانت", color = C.Gold)
        }
    }
}

/** Keeps only the owner code itself, whatever else was copied with it (spaces, quotes, ``` …). */
fun cleanKey(raw: String): String {
    val t = raw.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }
    val i = t.indexOf("MIG")
    return if (i >= 0) t.substring(i) else t
}
