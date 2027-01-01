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
/** Tema (arka plan rengi) + vurgu rengi. Yazı rengi temaya göre zıt seçilir (otomatik). */
object UiTheme {
    data class Tm(val name: String, val bg: Long, val panel: Long, val darkText: Boolean)
    val themes = listOf(
        Tm("Siyah", 0xFF111317, 0xFF1A1E24, false),
        Tm("Mavi", 0xFF0A2540, 0xFF123A63, false),
        Tm("Sarı", 0xFFFFC400, 0xFFE0A800, true),
        Tm("Turuncu", 0xFFC2410C, 0xFFE2560F, false),
        Tm("Yeşil", 0xFF14532D, 0xFF1B6B3A, false),
        Tm("Beyaz", 0xFFF1F3F6, 0xFFE4E8ED, true))
    val accentList = listOf("Mavi" to Color(0xFF00E5FF), "Kırmızı" to Color(0xFFE53935), "Sarı" to Color(0xFFFFC107), "Yeşil" to Color(0xFF43A047))
    var accentIdx by mutableIntStateOf(0)
    var themeIdx by mutableIntStateOf(0)
    /** Butonlar ve kanal listesi yarı saydam: arkadaki yayın görünür. */
    var transparent by mutableStateOf(false)
    val tm: Tm get() = themes[themeIdx.coerceIn(0, themes.size - 1)]
    val light get() = tm.darkText
    // accent: temaya göre kontrast ayarlanır (açık temada koyulaşır, koyu temada çok koyuysa açılır)
    val accent: Color get() {
        val c = accentList[accentIdx.coerceIn(0, accentList.size - 1)].second
        val l = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        return when {
            light && l > 0.45f -> androidx.compose.ui.graphics.lerp(c, Color.Black, 0.5f)
            !light && l < 0.22f -> androidx.compose.ui.graphics.lerp(c, Color.White, 0.35f)
            else -> c
        }
    }
    fun lumOf(c: Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
    /** Vurgu (buton) arka planı üstündeki yazı: açık renkte koyu, koyu renkte beyaz. */
    val onAccent: Color get() = if (lumOf(accent) > 0.55f) Color(0xFF101317) else Color.White
    val fg: Color get() = if (light) Color(0xFF101317) else Color(0xFFFFFFFF)
    val fg2: Color get() = if (light) Color(0xFF3A424C) else Color(0xFFC6CDD6)
    val bg: Color get() = Color(tm.bg)
    val panel: Color get() = Color(tm.panel).let { if (transparent) it.copy(alpha = if (light) .70f else .62f) else it }
    val panelSoft: Color get() = Color(tm.panel).let { if (transparent) it.copy(alpha = if (light) .45f else .40f) else it.copy(alpha = .70f) }
    fun load(ctx: android.content.Context) {
        val p = Prefs.p(ctx)
        accentIdx = p.getInt("ui_accent", 0)
        if (p.contains("ui_theme")) themeIdx = p.getInt("ui_theme", 0) else themeIdx = if (p.getInt("ui_style", 0) == 1) 5 else 0
        transparent = if (p.contains("ui_transp")) p.getBoolean("ui_transp", false) else p.getInt("ui_style", 0) == 2
    }
    fun save(ctx: android.content.Context) {
        Prefs.p(ctx).edit().putInt("ui_accent", accentIdx).putInt("ui_theme", themeIdx).putBoolean("ui_transp", transparent).remove("ui_style").apply() }
}
val BgDark: Color get() = UiTheme.bg
val Cyan: Color get() = UiTheme.accent
/** Tema metin rengi (siyah temada beyaz, beyaz temada koyu). */
val White: Color get() = UiTheme.fg
val Gray2: Color get() = UiTheme.fg2
/** Kanal listesi / çubuk arka planı (şeffaf temada yarı saydam). */
val PanelBg: Color get() = UiTheme.panel
/** Kanal listesi / ayar penceresi arka planı (şeffaflık açıkken yarı saydam: arkadaki yayın görünür). */
val SheetBg: Color get() = if (UiTheme.transparent) UiTheme.bg.copy(alpha = .82f) else UiTheme.bg
@Composable private fun colors() = darkColorScheme(
    primary = Cyan, secondary = Accent2, background = UiTheme.bg, surface = UiTheme.panel, surfaceVariant = UiTheme.panelSoft, onPrimary = Color(0xFF101317),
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
