package com.gashtiar.ahmadburhan

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The post, full screen, opened by itself the moment it arrives (also over the lock screen). */
class PostActivity : ComponentActivity() {
    private var id by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        setShowWhenLocked(true); setTurnScreenOn(true)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        take(intent)
        setContent { AppTheme { PostPage(id) { Sounds.stop(); finish() } } }
    }

    private fun take(i: Intent) {
        id = i.getStringExtra("id")
        if (i.getBooleanExtra("fresh", false)) {
            i.removeExtra("fresh")
            Posts.all().firstOrNull { it.id == id }?.let { Sounds.play(this, it.sound) }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }
    override fun onDestroy() { Sounds.stop(); super.onDestroy() }
}

@Composable
private fun PostPage(id: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val p = remember(id) { Posts.all().firstOrNull { it.id == id } }
    if (p == null) { LaunchedEffect(Unit) { onClose() }; return }
    LaunchedEffect(p.id) { Posts.markRead(p.id) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A2A63), C.Navy, C.Night)))) {
        Column(Modifier.systemBarsPadding().padding(16.dp).fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(52.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("ئەحمەد بورهان", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Text("پۆستی نوێ · ${timeText(p.time)}", color = C.Muted, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.Card)
                    .border(1.dp, C.Gold.copy(alpha = 0.35f), RoundedCornerShape(26.dp))
                    .verticalScroll(rememberScrollState())
            ) {
                if (p.hasImage) NetImage(Posts.imageFile(ctx, p.id).path, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 420.dp), crop = false)
                Column(Modifier.padding(18.dp)) {
                    if (p.title.isNotBlank()) Text(p.title, color = C.Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
                    if (p.body.isNotBlank()) SelectionContainer {
                        Text(p.body, color = C.Text, fontSize = 18.sp, lineHeight = 32.sp, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (p.link.isNotBlank()) {
                Button(onClick = { Sounds.stop(); openLink(ctx, p.link) }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.Blue, contentColor = Color.White)) {
                    Icon(if (isVideo(p.link)) Icons.Rounded.PlayCircle else Icons.Rounded.OpenInNew, null); Spacer(Modifier.width(8.dp))
                    Text(if (isVideo(p.link)) "سەیرکردنی ڤیدیۆکە" else "کردنەوەی لینکەکە", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.Gold, contentColor = C.Night)) {
                Icon(Icons.Rounded.Check, null); Spacer(Modifier.width(8.dp))
                Text("تێگەیشتم", fontWeight = FontWeight.Bold, fontSize = 19.sp)
            }
        }
    }
}

fun timeText(t: Long): String = java.text.SimpleDateFormat("yyyy/MM/dd · HH:mm", java.util.Locale.US).format(java.util.Date(t))
