package com.engplayer.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.BackHandler
import androidx.activity.compose.BackHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/* GPlayer tarzı görünüm: mavi kutucuklar, Canlı TV listesi + ön izleme, film bilgileri sayfası. */

val GpOrange: Color get() = Cyan
val GpBlue = Color(0xFF1E88E5)
val GpTeal = Color(0xFF26B8A2)

/** "Seç İzle" kutucuğu: ▶ | ad + sayı | > */
@Composable
fun GpTiles(entries: List<Triple<String, Int, () -> Unit>>) {
    val first = remember { FocusRequester() }
    LaunchedEffect(entries.size) { runCatching { first.requestFocus() } }
    LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(entries, key = { i, e -> "t$i-${e.first}" }) { i, e -> GpTiles(entries[i], if (i == 0) first else null) }
    }
}

@Composable
private fun GpTiles(e: Triple<String, Int, () -> Unit>, requester: FocusRequester?) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    val m = Modifier.fillMaxWidth().heightIn(min = 66.dp)
        .border(3.dp, if (f) Color.White else Color.Transparent, shape).padding(3.dp)
        .background(GpOrange, shape)
        .onFocusChanged { f = it.isFocused }
        .clickable { e.third() }
    Row(if (requester != null) m.focusRequester(requester) else m, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = 10.dp).size(46.dp, 34.dp).border(1.5.dp, Color.White, RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center) { Text("▶", color = Color.White, fontSize = 17.sp) }
        Text(e.first, color = Color.White, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        Text(if (e.second >= 0) e.second.toString() else "", color = Color.White, fontSize = 17.sp)
        Text("  >", color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(end = 10.dp))
    }
}

/* ---------- Canlı TV (GPlayer "Canlı") ---------- */

@Composable
fun GpLive(p: Playlist, all: List<StreamItem>, cats: List<Category>, loading: Boolean, retry: () -> Unit,
           onPlay: (List<StreamItem>, Int) -> Unit) {
    val ctx = LocalContext.current
    var catIdx by remember(all) { mutableIntStateOf(-1) } // -1 = tümü
    var pf by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    val base = remember(all, pf) { if (pf.isBlank()) all else all.filter { Panels.ownerKey(it) == pf } }
    val catId = if (catIdx >= 0) cats.getOrNull(catIdx)?.id else null
    val list = remember(base, catId, q) {
        base.filter { (catId == null || it.categoryId == catId) && (q.isBlank() || it.name.contains(q, true)) }
    }
    val catName = if (catIdx >= 0) cats.getOrNull(catIdx)?.name ?: "Tümü" else "Tüm Kanallar"
    var focused by remember { mutableStateOf(0) }
    var previewIdx by remember { mutableIntStateOf(0) } // üzerinde gezinilen kanal (otomatik önizleme)
    var picked by remember { mutableIntStateOf(-1) }   // OK ile seçilen kanal; 2. OK tam ekran
    LaunchedEffect(list) { if (previewIdx >= list.size) previewIdx = 0; picked = -1 }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        // başlık: ◄ TR | HABER ►
        Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Color.White, fontSize = 30.sp, modifier = Modifier.clickable { catIdx = (catIdx - 1 + cats.size + 1) % (cats.size + 1) }
                .padding(horizontal = 18.dp))
            Text(catName.uppercase(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("›", color = Color.White, fontSize = 30.sp, modifier = Modifier.clickable { catIdx = (catIdx + 2) % (cats.size + 1) }
                .padding(horizontal = 18.dp))
        }
        if (Panels.map.size > 1) PanelChips(pf, { pf = it })
        Row(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(.8f).fillMaxHeight().background(Color(0xB3121519), RoundedCornerShape(4.dp))) {
                if (loading) { CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp)); Text("Kanallar yükleniyor…", modifier = Modifier.padding(12.dp)) }
                else if (all.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                    Text("Kanallar yüklenemedi", color = Accent, modifier = Modifier.weight(1f)); ActionButton("Tekrar Dene", retry)
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(list, key = { i, it -> "c$i-${it.id}" }) { i, ch ->
                        var f by remember { mutableStateOf(false) }
                        val shape = RoundedCornerShape(2.dp)
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .onFocusChanged { f = it.isFocused; if (it.isFocused) focused = i }
                            .focusRequester(if (i == 0) first else remember { FocusRequester() })
                            .border(2.dp, if (f) Color(0x66FFFFFF) else Color.Transparent, shape)
                            .background(if (f) Color(0x33FFFFFF) else Color.Transparent)
                            .clickable { if (picked == i) onPlay(list, i) else { picked = i; previewIdx = i } },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("%03d".format(i + 1), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(72.dp), textAlign = TextAlign.Center)
                            Box(Modifier.size(52.dp, 40.dp).background(Color.White, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                                AsyncImage(model = ch.icon, contentDescription = ch.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(3.dp))
                            }
                            if (i == focused) Text(if (picked == i) " ▶" else "…", color = if (picked == i) Color(0xFF4CAF50) else Cyan, fontSize = 18.sp, modifier = Modifier.padding(start = 10.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(ch.name, color = Color.White, fontSize = 17.sp, maxLines = 1,
                                modifier = (if (f || picked == i) Modifier.weight(1f).basicMarquee(initialDelayMillis = 600, repeatDelayMillis = 1800) else Modifier.weight(1f)).padding(end = 8.dp))
                        }
                    }
                }
            }
            PreviewPane(p, list.getOrNull(previewIdx), previewIdx + 1, list.size, Modifier.weight(2f).fillMaxHeight()) { ch ->
                val i = list.indexOf(ch); if (i >= 0) onPlay(list, i)
            }
        }
        Text("OK: ön izle  ·  2. OK: tam ekran  ·  ‹ › kategori  ·  🔍 arama  ·  Geri: kapat",
            color = Color.LightGray, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
    }
}

/* ---------- Kategori kutucukları (Seç İzle) ---------- */

@Composable
fun GpCategoryTiles(kind: StreamKind, items: List<StreamItem>, cats: List<Category>, onOpen: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val favIds = Prefs.favIds(ctx)
    val hist = Prefs.history(ctx)
    val favCount = remember(items, favIds) { items.count { "${it.kind}-${it.id}" in favIds } }
    val recentCount = remember(hist, kind) { hist.count { it.kind == kind } }
    val entries = buildList {
        add(Triple("TÜMÜ", items.size) { onOpen("", "Tümü") })
        add(Triple("FAVORİLER", favCount) { onOpen(FAV_CAT, "Favoriler") })
        add(Triple("SON İZLENEN", recentCount) { onOpen(RECENT_CAT, "Son İzlenen") })
        cats.forEach { c -> add(Triple(c.name, items.count { it.categoryId == c.id }) { onOpen(c.id, c.name) }) }
    }
    GpTiles(entries)
}

const val RECENT_CAT = "__recent__"

/* ---------- Film bilgileri (GPlayer "Film Bilgileri") ---------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GpMovieInfo(ctx: Context, p: Playlist, movie: StreamItem, onDismiss: () -> Unit) {
    val ph = BuildConfig.PHONE
    var info by remember { mutableStateOf(mapOf<String, String>()) }
    var favs by remember { mutableStateOf(Prefs.favIds(ctx)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(movie.id) {
        if (p.type == SourceType.XTREAM) runCatching { XtreamClient(p).movieInfo(movie.id) }.onSuccess { info = it }
        runCatching { first.requestFocus() }
    }
    val key = "${movie.kind}-${movie.id}"
    val fav = key in favs
    val resume = remember(movie.id) { Prefs.resumePos(ctx, movie) }
    var askResume by remember { mutableStateOf(false) }
    if (askResume) AlertDialog(onDismissRequest = { askResume = false },
        title = { Text("Kaldığınız yerden devam edilsin mi?") },
        text = { Text("%s  ·  kaldığınız yer: %d:%02d".format(movie.name, resume / 60000, resume / 1000 % 60)) },
        confirmButton = { TextButton({ askResume = false; onDismiss(); playItem(ctx, p, movie, startMs = resume) }) { Text("Devam Et", color = Cyan, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ askResume = false; Prefs.clearResumePos(ctx, movie); onDismiss(); playItem(ctx, p, movie) }) { Text("Baştan Başlat") } })
    val title = movie.name
    val year = Regex("\\((\\d{4})\\)|-(\\s*\\d{4})\\s*$").find(title)?.let { it.groupValues[1].ifBlank { it.groupValues[2] }.trim() }
        ?: info["releasedate"]?.take(4).orEmpty()
    val poster = info["cover"]?.takeIf { it.isNotBlank() } ?: movie.icon
    BackHandler { onDismiss() }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(decorFitsSystemWindows = false, usePlatformDefaultWidth = false)) {
        Surface(color = Color(0xFF20252D), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(model = poster, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    alpha = 0.18f, modifier = Modifier.fillMaxSize())
                Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .background(Brush.verticalGradient(listOf(Color(0xAA1A1E25), Color(0xF21A1E25)))).padding(horizontal = if (ph) 16.dp else 40.dp, vertical = if (ph) 8.dp else 22.dp)) {
                    Box(Modifier.fillMaxWidth().background(Color(0x33121418), RoundedCornerShape(4.dp)).padding(vertical = if (ph) 6.dp else 12.dp)) {
                        if (ph) Box(Modifier.align(Alignment.CenterStart).padding(start = 6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF1E5A73))
                            .clickable { onDismiss() }.padding(horizontal = 12.dp, vertical = 8.dp)) { Text("← Geri", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                        Text("FİLM BİLGİLERİ", color = Color.White, fontSize = if (ph) 18.sp else 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(if (ph) 8.dp else 18.dp))
                    Row {
                        Column(Modifier.width(if (ph) 130.dp else 200.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(model = poster, contentDescription = movie.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                modifier = Modifier.width(if (ph) 122.dp else 190.dp).aspectRatio(.68f).background(Color(0xFF0D1014))
                                    .then(if (ph) Modifier else Modifier))
                            Spacer(Modifier.height(if (ph) 6.dp else 12.dp))
                            val r = info["rating"]?.toFloatOrNull()?.div(2f) ?: 0f
                            val full = r.roundToInt().coerceIn(0, 5)
                            Text("★".repeat(full) + "☆".repeat(5 - full), color = Color.Gray, fontSize = if (ph) 14.sp else 22.sp, letterSpacing = if (ph) 2.sp else 6.sp)
                        }
                        Spacer(Modifier.width(if (ph) 14.dp else 34.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title + (if (year.isNotBlank() && !title.contains(year)) " - $year" else ""), color = GpOrange,
                                fontSize = if (ph) 20.sp else 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(if (ph) 6.dp else 16.dp))
                            @Composable fun row(label: String, value: String?) {
                                if (value.isNullOrBlank()) return
                                Row(Modifier.padding(vertical = if (ph) 2.dp else 5.dp)) {
                                    Text(label, color = Color.LightGray, fontSize = if (ph) 14.sp else 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(if (ph) 135.dp else 210.dp))
                                    Text(value, color = Color.White, fontSize = if (ph) 14.sp else 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            row("Yönetmen:", info["director"])
                            row("Yayınlanma Tarihi:", info["releasedate"])
                            row("Süre:", info["duration"])
                            row("Tür:", info["genre"])
                            row("Oyuncular:", info["actors"])
                            Spacer(Modifier.height(if (ph) 10.dp else 20.dp))
                            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(if (ph) 8.dp else 12.dp),
                                verticalArrangement = Arrangement.spacedBy(if (ph) 8.dp else 12.dp), maxItemsInEachRow = if (ph) 3 else Int.MAX_VALUE) {
                                val mm = "%d:%02d".format(resume / 60000, resume / 1000 % 60)
                                GpButton(if (resume > 0) "▶  Devam Et ($mm)" else "▶  Oynat",
                                    Brush.linearGradient(listOf(Color(0xFF2BB5A0), GpBlue)), first, ph) {
                                    if (resume > 0) askResume = true else { onDismiss(); playItem(ctx, p, movie) }
                                }
                                if (resume > 0) GpButton("↺  Baştan", Brush.linearGradient(listOf(Color(0xFF546E7A), Color(0xFF78909C))), null, ph) {
                                    Prefs.clearResumePos(ctx, movie); onDismiss(); playItem(ctx, p, movie)
                                }
                                val tr = info["trailer"]?.takeIf { it.isNotBlank() }
                                if (!tr.isNullOrBlank()) GpButton("Fragmanı izle", Brush.linearGradient(listOf(Color(0xFF1E88E5), Color(0xFF42A5F5))), null, ph) {
                                    runCatching {
                                        val u = if (tr.startsWith("http")) tr else "https://www.youtube.com/watch?v=$tr"
                                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                                GpButton("Harici Oynatıcı", Brush.linearGradient(listOf(Color(0xFF7E57C2), Color(0xFF9575CD))), null, ph) {
                                    runCatching {
                                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW)
                                            .setDataAndType(android.net.Uri.parse(streamUrl(p, movie)), "video/*")
                                            .putExtra("title", movie.name).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }.onFailure { android.widget.Toast.makeText(ctx, "Harici oynatıcı bulunamadı", android.widget.Toast.LENGTH_SHORT).show() }
                                }
                                GpButton(if (fav) "★  Favoriden Çıkar" else "☆  Favorilere Ekle",
                                    Brush.linearGradient(listOf(Color(0xFF00C4E0), GpOrange)), null, ph) {
                                    Prefs.toggleFavItem(ctx, movie); favs = Prefs.favIds(ctx)
                                }
                            }
                        }
                    }
                    val plot = info["plot"].orEmpty()
                    if (plot.isNotBlank()) Text(plot, color = Color.White, fontSize = if (ph) 13.sp else 16.sp, lineHeight = if (ph) 18.sp else 23.sp, maxLines = 6, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GpButton(text: String, brush: Brush, requester: FocusRequester?, small: Boolean = false, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val m = Modifier.widthIn(min = if (small) 104.dp else 170.dp, max = if (small) 200.dp else 320.dp).height(if (small) 40.dp else 52.dp).background(brush, RoundedCornerShape(3.dp))
        .border(if (f) 3.dp else 0.dp, Color.White, RoundedCornerShape(3.dp))
        .clickable { onClick() }
    val m2 = if (requester != null) m.focusRequester(requester) else m
    Box(m2.then(Modifier.onFocusChanged { f = it.isFocused }), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = if (small) 13.sp else 18.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp))
    }
}
