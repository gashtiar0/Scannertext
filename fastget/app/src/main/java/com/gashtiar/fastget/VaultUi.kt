package com.gashtiar.fastget

import android.accounts.AccountManager
import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val VBg = Color(0xFF0E0F14)
private val VCard = Color(0xFF181A22)
private val VCard2 = Color(0xFF22252F)
private val VRed = Color(0xFFE8344E)
private val VMuted = Color(0xFF9297A8)
private val VGreen = Color(0xFF34D399)

private enum class VStep { Setup, Confirm, Mail, Code, Locked, Forgot, Open }

@Composable
fun VaultScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(if (Vault.hasPin(ctx)) VStep.Locked else VStep.Setup) }
    var first by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var resetting by remember { mutableStateOf(false) }
    BackHandler { onClose() }

    Box(Modifier.fillMaxSize().background(VBg).statusBarsPadding().navigationBarsPadding()) {
        AnimatedContent(step, transitionSpec = {
            (fadeIn(tween(320)) + slideInHorizontally(tween(320)) { -it / 5 }) togetherWith (fadeOut(tween(200)) + slideOutHorizontally(tween(200)) { it / 5 })
        }, label = "vault") { s ->
            when (s) {
                VStep.Setup -> PinPad(if (resetting) "وشەی نهێنی نوێ دابنێ" else "وشەی نهێنی بۆ ڤاوڵت دابنێ", "4 تا 8 ژمارە") { first = it; step = VStep.Confirm; true }
                VStep.Confirm -> PinPad("دووبارەی بکەوە", "هەمان ژمارە") {
                    if (it != first) { Toast.makeText(ctx, "وەک یەک نین", Toast.LENGTH_SHORT).show(); step = VStep.Setup; false }
                    else {
                        Vault.setPin(ctx, it)
                        if (resetting) { resetting = false; step = VStep.Open; Toast.makeText(ctx, "✓ وشەی نهێنی گۆڕدرا", Toast.LENGTH_SHORT).show() }
                        else step = VStep.Mail
                        true
                    }
                }
                VStep.Mail -> MailStep { code = Vault.newRecovery(ctx); step = VStep.Code }
                VStep.Code -> CodeStep(code) { step = VStep.Open }
                VStep.Locked -> PinPad("ڤاوڵتی نهێنی", "وشەی نهێنی بنووسە", forgot = { step = VStep.Forgot }) {
                    if (Vault.check(ctx, it)) { step = VStep.Open; true } else false
                }
                VStep.Forgot -> ForgotStep(onBack = { step = VStep.Locked }) { resetting = true; step = VStep.Setup }
                VStep.Open -> VaultFiles(onLock = onClose)
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).padding(6.dp)) { Icon(Icons.Rounded.Close, null, tint = Color.White) }
    }
}

// ---------------------------------------------------------------- PIN pad with animated dots and shake

@Composable
private fun PinPad(title: String, sub: String, forgot: (() -> Unit)? = null, onDone: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun submit() {
        if (pin.length < 4) return
        val ok = onDone(pin)
        if (!ok) scope.launch { for (x in listOf(24f, -24f, 16f, -16f, 8f, 0f)) shake.animateTo(x, tween(55)); pin = "" }
    }
    val pulse = rememberInfiniteTransition(label = "p").animateFloat(1f, 1.08f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "s")
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(40.dp))
        Box(Modifier.size(84.dp).scale(pulse.value).clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(VRed, Color(0xFF8B1E3F)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Lock, null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(sub, color = VMuted, fontSize = 13.sp)
        Spacer(Modifier.height(26.dp))
        Row(Modifier.graphicsLayer { translationX = shake.value }, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(maxOf(4, pin.length)) { i ->
                val filled = i < pin.length
                val sz by animateDpAsState(if (filled) 18.dp else 14.dp, spring(Spring.DampingRatioMediumBouncy), label = "d")
                Box(Modifier.size(sz).clip(CircleShape).background(if (filled) VRed else VCard2))
            }
        }
        Spacer(Modifier.weight(1f))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
        keys.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { k ->
                    var pressed by remember { mutableStateOf(false) }
                    val sc by animateFloatAsState(if (pressed) 0.85f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "k")
                    Box(Modifier.padding(8.dp).size(74.dp).scale(sc).clip(CircleShape)
                        .background(if (k == "✓") VRed else VCard)
                        .clickable {
                            pressed = true; scope.launch { delay(90); pressed = false }
                            when (k) { "⌫" -> pin = pin.dropLast(1); "✓" -> submit(); else -> if (pin.length < 8) pin += k }
                        }, contentAlignment = Alignment.Center) {
                        when (k) {
                            "⌫" -> Icon(Icons.Rounded.Backspace, null, tint = Color.White)
                            "✓" -> Icon(Icons.Rounded.Check, null, tint = Color.White)
                            else -> Text(k, fontSize = 26.sp, color = Color.White, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        if (forgot != null) TextButton(onClick = forgot) { Text("وشەی نهێنیم بیرچووە؟", color = VRed) } else Spacer(Modifier.height(48.dp))
    }
}

// ---------------------------------------------------------------- link a Gmail for recovery

@Composable
private fun MailStep(onNext: () -> Unit) {
    val ctx = LocalContext.current
    var mail by remember { mutableStateOf(Vault.email(ctx)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.let { mail = it; Vault.setEmail(ctx, it) }
    }
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(26.dp)).background(VCard), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AlternateEmail, null, tint = VRed, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("گیمەیڵەکەت ببەستەوە", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("ئەگەر وشەی نهێنیت بیرچوو، بە هەمان گیمەیڵ و قوفڵی مۆبایلەکەت دەیگەڕێنیتەوە.", color = VMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        Button(onClick = {
            runCatching { pick.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)) }
        }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
            Text("G", fontWeight = FontWeight.Black, color = Color(0xFF4285F4), fontSize = 20.sp); Spacer(Modifier.width(10.dp))
            Text(if (mail.isEmpty()) "هەڵبژاردنی گیمەیڵ" else mail, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AnimatedVisibility(mail.isNotEmpty()) { Text("✓ بەسترایەوە", color = VGreen, modifier = Modifier.padding(8.dp)) }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onNext, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = VRed)) {
            Text(if (mail.isEmpty()) "ئێستا نا، دواتر" else "بەردەوامبە", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CodeStep(code: String, onNext: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.Key, null, tint = VRed, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text("کۆدی گەڕاندنەوە", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("ئەم کۆدە بنووسە یان وێنەی بگرە. تەنها ئەمجارە پیشان دەدرێت.", color = VMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Text(code, fontFamily = FontFamily.Monospace, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(VCard).padding(horizontal = 22.dp, vertical = 16.dp))
        TextButton(onClick = {
            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("code", code))
            Toast.makeText(ctx, "کۆپی کرا", Toast.LENGTH_SHORT).show()
        }) { Icon(Icons.Rounded.ContentCopy, null, tint = VRed); Spacer(Modifier.width(6.dp)); Text("کۆپیکردن", color = VRed) }
        Spacer(Modifier.height(20.dp))
        Button(onClick = onNext, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = VRed)) {
            Text("نووسیم، بچۆ ژوورەوە", fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------------------------------------------------------- forgot PIN: backup code, or Gmail + phone lock

@Composable
private fun ForgotStep(onBack: () -> Unit, onVerified: () -> Unit) {
    val ctx = LocalContext.current
    var code by remember { mutableStateOf("") }
    val saved = Vault.email(ctx)
    val km = ctx.getSystemService(KeyguardManager::class.java)
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) onVerified() else Toast.makeText(ctx, "پشتڕاست نەکرایەوە", Toast.LENGTH_SHORT).show()
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val m = r.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) ?: return@rememberLauncherForActivityResult
        if (!m.equals(saved, true)) { Toast.makeText(ctx, "ئەمە ئەو گیمەیڵە نییە کە بەستراوە", Toast.LENGTH_LONG).show(); return@rememberLauncherForActivityResult }
        if (km?.isKeyguardSecure == true) {
            @Suppress("DEPRECATION")
            km.createConfirmDeviceCredentialIntent("داگری خێرا", "قوفڵی مۆبایلەکەت بکەرەوە")?.let { confirm.launch(it) } ?: onVerified()
        } else onVerified()
    }
    BackHandler { onBack() }
    LazyColumn(Modifier.fillMaxSize().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Spacer(Modifier.height(40.dp)); Text("گەڕاندنەوەی وشەی نهێنی", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White) }
        item { Text("فایلەکانت نافەوتێن — تەنها وشەی نهێنی نوێ دادەنێیت.", color = VMuted, fontSize = 13.sp) }
        if (saved.isNotEmpty()) item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(VCard).padding(16.dp)) {
                Text("ڕێگای ١: گیمەیڵ", color = VRed, fontWeight = FontWeight.Bold)
                Text(saved.replace(Regex("(?<=.{2}).(?=[^@]*@)"), "•"), color = VMuted, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Button(onClick = { runCatching { pick.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)) } },
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
                    Text("G", fontWeight = FontWeight.Black, color = Color(0xFF4285F4)); Spacer(Modifier.width(8.dp)); Text("پشتڕاستکردنەوە بە گیمەیڵ")
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(VCard).padding(16.dp)) {
                Text(if (saved.isNotEmpty()) "ڕێگای ٢: کۆدی گەڕاندنەوە" else "کۆدی گەڕاندنەوە", color = VRed, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("XXXX-XXXX-XXXX") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), shape = RoundedCornerShape(14.dp))
                Spacer(Modifier.height(8.dp))
                Button(onClick = { if (Vault.checkRecovery(ctx, code)) onVerified() else Toast.makeText(ctx, "کۆدەکە هەڵەیە", Toast.LENGTH_SHORT).show() },
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = VRed)) { Text("پشتڕاستکردنەوە") }
            }
        }
    }
}

// ---------------------------------------------------------------- the open vault

@Composable
private fun VaultFiles(onLock: () -> Unit) {
    val ctx = LocalContext.current
    val files = remember(Vault.changed.intValue) { Vault.files(ctx) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🔓 ڤاوڵت", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("${files.size} فایل · شاراوە لە گەلەری و ئەپەکانی تر", color = VMuted, fontSize = 12.sp)
            }
            FilledTonalButton(onClick = onLock, colors = ButtonDefaults.filledTonalButtonColors(containerColor = VCard2)) {
                Icon(Icons.Rounded.Lock, null, tint = VRed); Spacer(Modifier.width(6.dp)); Text("قوفڵ", color = Color.White)
            }
        }
        if (files.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Rounded.VisibilityOff, null, tint = VMuted, modifier = Modifier.size(64.dp))
                Text("ڤاوڵت بەتاڵە", color = Color.White, fontWeight = FontWeight.Bold)
                Text("لە «داگیراوەکان» دوگمەی 🔒 شاردنەوە دابگرە بۆ هێنانی فایل بۆ ئێرە.", color = VMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            return
        }
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(files, key = { it.name }) { f ->
                val m = Vault.mime(f)
                val media = m.startsWith("video") || m.startsWith("audio")
                fun open() {
                    val u = Vault.uri(ctx, f)
                    if (media) ctx.startActivity(Intent(ctx, PlayerActivity::class.java).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, m).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                }
                Column(Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(20.dp)).background(VCard).clickable { open() }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(VCard2), contentAlignment = Alignment.Center) {
                            Icon(if (m.startsWith("audio")) Icons.Rounded.MusicNote else if (m.startsWith("video")) Icons.Rounded.Movie else Icons.Rounded.InsertDriveFile, null, tint = VRed)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.White)
                            Text(Dl.sizeText(f.length()), color = VMuted, fontSize = 12.sp)
                        }
                    }
                    Row {
                        TextButton(onClick = { open() }) { Icon(Icons.Rounded.PlayArrow, null, tint = VRed); Text(" کردنەوە", color = Color.White) }
                        TextButton(onClick = { runCatching { Vault.unhide(ctx, f) }.onSuccess { Toast.makeText(ctx, "گەڕێندرایەوە بۆ Download/FastGet", Toast.LENGTH_SHORT).show() } }) {
                            Icon(Icons.Rounded.Visibility, null, tint = VRed); Text(" دەرخستن", color = Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { Vault.delete(f) }) { Icon(Icons.Rounded.DeleteOutline, null, tint = VRed) }
                    }
                }
            }
        }
    }
}
