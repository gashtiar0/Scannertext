package com.gashtiar.ahmadburhan

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object C {
    val Night = Color(0xFF070E24)
    val Navy = Color(0xFF0B1430)
    val Card = Color(0xFF14204A)
    val CardHi = Color(0xFF1C2B5E)
    val Gold = Color(0xFFE2BE6A)
    val GoldDeep = Color(0xFFB8913F)
    val Text = Color(0xFFF3EFE4)
    val Muted = Color(0xFF9AA6C8)
    val Blue = Color(0xFF2AABEE)   // Telegram blue
    val Red = Color(0xFFE5484D)
    val headerBrush = Brush.verticalGradient(listOf(Color(0xFF1A2A63), Navy))
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(
        primary = C.Gold, onPrimary = C.Night, background = C.Navy, surface = C.Card, onSurface = C.Text,
        surfaceVariant = C.CardHi, onSurfaceVariant = C.Muted, secondary = C.Blue, error = C.Red
    )) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(color = C.Navy, contentColor = C.Text) { content() }
        }
    }
}

/** His photo in a gold ring. */
@Composable
fun Avatar(size: Dp, ring: Dp = 3.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Brush.sweepGradient(listOf(C.Gold, C.GoldDeep, C.Gold, Color.White, C.Gold))).padding(ring)) {
        Image(painterResource(R.drawable.ahmad), "ئەحمەد بورهان", contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(CircleShape).border(2.dp, C.Navy, CircleShape))
    }
}

/** Loads a picture (file path or web address) in the background. */
@Composable
fun NetImage(src: String, modifier: Modifier, crop: Boolean = true) {
    var bmp by remember(src) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(src) { bmp = withContext(Dispatchers.IO) { Images.load(src)?.asImageBitmap() } }
    Box(modifier.background(C.CardHi), contentAlignment = Alignment.Center) {
        bmp?.let { Image(it, null, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            ?: CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = C.Gold)
    }
}

fun cardShape() = RoundedCornerShape(22.dp)
