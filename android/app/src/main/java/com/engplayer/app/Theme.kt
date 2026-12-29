package com.engplayer.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest

val Accent = Color(0xFFFF3D57)
val Accent2 = Color(0xFF7B2FF7)
val BgDark = Color(0xFF111317)
val Cyan = Color(0xFF00E5FF)
private val colors = darkColorScheme(
    primary = Accent, secondary = Accent2, background = BgDark, surface = Color(0xFF1A1E24),
    surfaceVariant = Color(0xFF252B34), onPrimary = Color.White, onBackground = Color.White, onSurface = Color.White
)

/** Cihaz tipine göre genel ölçek: telefondaki taşmayı önler. */
fun uiScale(deviceType: String): Float = when (deviceType) {
    "phone" -> 0.72f
    "tablet" -> 0.88f
    else -> 1f
}

@Composable
fun EngTheme(content: @Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var device by remember { mutableStateOf(Prefs.deviceType(ctx)) }
    LaunchedEffect(Unit) { while (true) { val d = Prefs.deviceType(ctx); if (d != device) device = d; kotlinx.coroutines.delay(800) } }
    val base = androidx.compose.ui.platform.LocalDensity.current
    val scaled = androidx.compose.ui.unit.Density(base.density * uiScale(device), base.fontScale)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
        MaterialTheme(colorScheme = colors) {
            Surface(modifier = Modifier.fillMaxSize(), color = BgDark) { content() }
        }
    }
}

@Composable
fun BrandBackground(branding: Branding, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Accent2.copy(alpha = .85f), BgDark, Accent.copy(alpha = .3f))))) {
        if (branding.backgroundUrl.isNotBlank()) {
            AsyncImage(model = branding.backgroundUrl, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(BgDark.copy(alpha = .55f)))
        }
        content()
    }
}

@Composable
fun Logo(branding: Branding, size: Dp = 110.dp, textSize: Int = 26) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(Brush.linearGradient(listOf(Accent2, Accent))),
        contentAlignment = Alignment.Center) {
        if (branding.logoUrl.isNotBlank()) {
            AsyncImage(model = ImageRequest.Builder(ctx).data(branding.logoUrl).crossfade(true).build(),
                contentDescription = "Logo", contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo), modifier = Modifier.fillMaxSize())
        } else {
            Image(painterResource(R.drawable.logo), contentDescription = "Logo",
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
