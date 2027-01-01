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
import androidx.compose.runtime.*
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
/** Tema: stil (siyah / beyaz / şeffaf) + vurgu rengi (mavi / kırmızı / sarı / yeşil). */
object UiTheme {
    val accentList = listOf("Mavi" to Color(0xFF00E5FF), "Kırmızı" to Color(0xFFE53935), "Sarı" to Color(0xFFFFC107), "Yeşil" to Color(0xFF43A047))
    var accentIdx by mutableIntStateOf(0)
    var style by mutableIntStateOf(0) // 0 siyah, 1 beyaz, 2 şeffaf
    val accent: Color get() = accentList[accentIdx.coerceIn(0, 3)].second
    val light get() = style == 1
    val fg: Color get() = if (light) Color(0xFF15191E) else Color.White
    val fg2: Color get() = if (light) Color(0xFF4C5560) else Color(0xFFB0B8C2)
    val bg: Color get() = if (light) Color(0xFFF1F3F6) else Color(0xFF111317)
    val panel: Color get() = when (style) { 1 -> Color(0xE6FFFFFF); 2 -> Color(0x661A1E24); else -> Color(0xE61A1E24) }
    val panelSoft: Color get() = when (style) { 1 -> Color(0x80FFFFFF); 2 -> Color(0x401A1E24); else -> Color(0xB31A1E24) }
    fun load(ctx: android.content.Context) {
        val p = Prefs.p(ctx); accentIdx = p.getInt("ui_accent", 0); style = p.getInt("ui_style", 0) }
    fun save(ctx: android.content.Context) {
        Prefs.p(ctx).edit().putInt("ui_accent", accentIdx).putInt("ui_style", style).apply() }
}
val BgDark: Color get() = UiTheme.bg
val Cyan: Color get() = UiTheme.accent
/** Tema metin rengi (siyah temada beyaz, beyaz temada koyu). */
val White: Color get() = UiTheme.fg
val Gray2: Color get() = UiTheme.fg2
/** Kanal listesi / çubuk arka planı (şeffaf temada yarı saydam). */
val PanelBg: Color get() = UiTheme.panel
@Composable private fun colors() = darkColorScheme(
    primary = Cyan, secondary = Accent2, background = UiTheme.bg, surface = if (UiTheme.light) Color.White else Color(0xFF1A1E24),
    surfaceVariant = if (UiTheme.light) Color(0xFFE3E7EC) else Color(0xFF252B34), onPrimary = Color.White,
    onBackground = UiTheme.fg, onSurface = UiTheme.fg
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
    LaunchedEffect(Unit) { UiTheme.load(ctx) }
    var device by remember { mutableStateOf(Prefs.deviceType(ctx)) }
    LaunchedEffect(Unit) { while (true) { val d = Prefs.deviceType(ctx); if (d != device) device = d; kotlinx.coroutines.delay(800) } }
    val base = androidx.compose.ui.platform.LocalDensity.current
    val scaled = androidx.compose.ui.unit.Density(base.density * uiScale(device), base.fontScale)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
        MaterialTheme(colorScheme = colors()) {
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
