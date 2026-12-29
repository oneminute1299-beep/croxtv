package com.engplayer.app

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.*

private suspend fun kindItems(p: Playlist, kind: StreamKind) =
    if (p.type == SourceType.M3U) Repo.m3uByKind(p, kind) else Repo.all(p, kind)

private fun formatExpiry(value: String): String {
    if (value.isBlank()) return "Belirtilmemiş"
    return value.toLongOrNull()?.takeUnless { it == 0L }?.let {
        val millis = if (it < 100000000000L) it * 1000L else it
        java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.forLanguageTag("tr-TR")).format(java.util.Date(millis))
    } ?: "Belirtilmemiş"
}

fun streamUrl(p: Playlist, item: StreamItem): String =
    item.url.ifBlank { if (item.kind == StreamKind.LIVE) UrlBuilder.live(p, item) else UrlBuilder.movie(p, item) }

fun download(ctx: Context, url: String, title: String) {
    runCatching {
        val ext = url.substringBefore('?').substringAfterLast('.', "mp4").takeIf { it.length in 2..4 } ?: "mp4"
        val safe = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
        val req = android.app.DownloadManager.Request(android.net.Uri.parse(url))
            .setTitle(title).setDescription("CROX TV indirme")
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "$safe.$ext")
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(req)
        android.widget.Toast.makeText(ctx, "İndirme başladı: $title", android.widget.Toast.LENGTH_SHORT).show()
    }.onFailure { android.widget.Toast.makeText(ctx, "İndirilemedi: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
}

private fun playExternal(ctx: Context, url: String, title: String) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(url), "video/*")
            .putExtra("title", title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun playItem(ctx: Context, p: Playlist, item: StreamItem, list: List<StreamItem>? = null) {
    if (item.kind == StreamKind.LIVE) {
        LiveCache.list = list?.takeIf { it.isNotEmpty() } ?: listOf(item)
        LiveCache.index = LiveCache.list.indexOf(item).coerceAtLeast(0)
    }
    val intent = Intent(ctx, PlayerActivity::class.java)
    intent.putExtra("url", item.url.ifBlank {
        if (item.kind == StreamKind.LIVE) UrlBuilder.live(p, item) else UrlBuilder.movie(p, item)
    })
    intent.putExtra("title", item.name).putExtra("logo", item.icon)
    intent.putExtra("category", item.categoryId).putExtra("kind", item.kind.name).putExtra("streamItemId", item.id).putExtra("icon", item.icon)
    intent.putExtra("live", item.kind == StreamKind.LIVE)
    if (p.type == SourceType.XTREAM) {
        intent.putExtra("xtream", true).putExtra("epgServer", p.server).putExtra("epgUser", p.username).putExtra("epgPass", p.password)
        if (item.kind == StreamKind.LIVE) intent.putExtra("streamId", item.id)
    }
    ctx.startActivity(intent)
}

enum class NavItem(val label: String) {
    LIVE("Canlı TV"), MOVIES("Filmler"), SERIES("Diziler"), HISTORY("Görüntülenim"), SETTINGS("Ayarlar"), EXIT("Çıkış")
}

@Composable
fun DashboardScreen(branding: Branding, activation: Activation, onLogout: () -> Unit, onExit: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var playlist by remember { mutableStateOf(Session.playlist ?: Prefs.playlists(ctx).firstOrNull()) }
    LaunchedEffect(Unit) { Session.playlist?.let { playlist = it } }
    var nav by remember { mutableStateOf(NavItem.LIVE) }
    var exit by remember { mutableStateOf(false) }
    var showChannels by remember { mutableStateOf(false) }
    var unpin by remember { mutableIntStateOf(0) }
    val firstNav = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstNav.requestFocus() }
    // Bitiş tarihi panelden alınır (Xtream exp_date)
    var expires by remember { mutableStateOf(activation.expires) }
    LaunchedEffect(activation.server, activation.username, activation.status) {
        if (activation.status != "active" || activation.type != "xtream") return@LaunchedEffect
        if (expires.isBlank()) runCatching { XtreamClient(Playlist(1, "", SourceType.XTREAM, activation.server, activation.username, activation.password)).expiry() }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { e -> expires = e; Prefs.setActivation(ctx, activation.copy(expires = e)) }
    }
    BackHandler {
        when {
            nav != NavItem.LIVE -> nav = NavItem.LIVE
            else -> exit = true
        }
    }
    val inactive = activation.status == "suspended" || activation.status == "expired"
    Column(Modifier.fillMaxSize().background(BgDark)) {
        // Üst yatay menü (TV kumandasıyla: ◄ ► menü, ▼ içerik)
        Row(Modifier.fillMaxWidth().background(Color(0xFF171B21)).padding(horizontal = 26.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(branding.appName, fontWeight = FontWeight.Black, fontSize = 24.sp, color = Color.White, modifier = Modifier.padding(end = 30.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(NavItem.entries.toList()) { item ->
                    key(item) {
                        FocusCard({
                            when (item) {
                                NavItem.EXIT -> exit = true
                                NavItem.SETTINGS -> { unpin++; nav = item }
                                else -> nav = item
                            }
                        }, Modifier.widthIn(min = 150.dp), if (item == NavItem.LIVE) firstNav else null) {
                            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(when (item) {
                                    NavItem.LIVE -> Icons.Filled.LiveTv; NavItem.MOVIES -> Icons.Filled.Movie
                                    NavItem.SERIES -> Icons.Filled.Tv; NavItem.HISTORY -> Icons.Filled.History; NavItem.SETTINGS -> Icons.Filled.Settings; NavItem.EXIT -> Icons.Filled.ExitToApp
                                }, null, tint = if (nav == item) Cyan else Color.LightGray)
                                Spacer(Modifier.width(10.dp))
                                Text(item.label, color = if (nav == item) Cyan else Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Logo(branding, 46.dp)
        }
        // Alt bilgi çubuğu
        Row(Modifier.fillMaxWidth().background(Color(0xFF0C0E12)).padding(horizontal = 26.dp, vertical = 8.dp)) {
            Text("Kullanıcı: " + activation.username.ifBlank { activation.name.ifBlank { "Misafir" } }, fontSize = 15.sp, color = Color.LightGray, modifier = Modifier.weight(1f))
            Text("Bitiş tarihi: " + formatExpiry(expires), fontSize = 15.sp, color = Color.LightGray, modifier = Modifier.weight(1f))
            Text("OK = liste · CH+ / CH- = kanal", fontSize = 14.sp, color = Color.Gray)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                inactive -> Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center) {
                    Logo(branding, 90.dp)
                    Spacer(Modifier.height(24.dp))
                    Text(branding.appName, fontSize = 36.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(20.dp))
                    Text(if (activation.status == "expired") "Aboneliğinizin süresi doldu." else "Hesabınız askıya alındı.", color = Accent, fontSize = 28.sp)
                    if (activation.message.isNotBlank()) Text(activation.message, fontSize = 20.sp, modifier = Modifier.padding(vertical = 18.dp))
                    ActionButton("Çıkış Yap", onLogout, modifier = Modifier.padding(top = 12.dp))
                }
                playlist == null -> Column(Modifier.fillMaxSize().padding(40.dp)) {
                    Text("Üyelik bilgileri bulunamadı.", fontSize = 28.sp)
                    ActionButton("Çıkış Yap", onLogout)
                }
                else -> {
                    val p = playlist!!
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 30.dp, vertical = 20.dp)) {
                        when (nav) {
                            NavItem.LIVE -> LiveScreen(p, { showChannels = true })
                            NavItem.MOVIES -> CatalogScreen(p, StreamKind.MOVIE)
                            NavItem.SERIES -> CatalogScreen(p, StreamKind.SERIES)
                            NavItem.HISTORY -> HistoryScreen(p)
                            NavItem.SETTINGS -> key(unpin) { SettingsScreen(activation, onLogout, branding) }
                            NavItem.EXIT -> Unit
                        }
                    }
                }
            }
        }
    }
    if (showChannels && playlist != null) ChannelListDialog(playlist!!) { showChannels = false }
    if (exit) ExitDialog({ exit = false }, { exit = false; onExit() })
}

@Composable
private fun DashboardRows(p: Playlist) {
    var movies by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var series by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        error = ""
        coroutineScope {
            launch {
                runCatching { kindItems(p, StreamKind.MOVIE) }.onSuccess { movies = it.sortedByDescending { s -> s.id }.take(16) }
                    .onFailure { error = it.message ?: "Liste yüklenemedi" }
            }
            launch {
                runCatching { kindItems(p, StreamKind.SERIES) }.onSuccess { series = it.sortedByDescending { s -> s.id }.take(16) }
                    .onFailure { error = it.message ?: "Liste yüklenemedi" }
            }
        }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Listeler yüklenemedi: $error", color = Accent, modifier = Modifier.weight(1f))
        ActionButton("Tekrar Dene", { retry++ })
    }
    DashboardRow("Yeni Eklenen Filmler", movies, p, StreamKind.MOVIE)
    Spacer(Modifier.height(24.dp))
    DashboardRow("Yeni Eklenen Diziler", series, p, StreamKind.SERIES)
    if (movies.isEmpty() && series.isEmpty() && error.isBlank()) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Cyan)
    }
}

@Composable
private fun DashboardRow(title: String, items: List<StreamItem>, p: Playlist, kind: StreamKind) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var selectedSeries by remember { mutableStateOf<StreamItem?>(null) }
    var selectedMovie by remember { mutableStateOf<StreamItem?>(null) }
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        items(items, key = { it.id }) { item ->
            PosterCard(item, {
                if (kind == StreamKind.SERIES && p.type == SourceType.XTREAM) selectedSeries = item
                else playItem(ctx, p, item)
            }, modifier = Modifier.width(160.dp))
        }
    }
    selectedSeries?.let { SeriesDetail(ctx, p, it) { selectedSeries = null } }
    selectedMovie?.let { MovieDetail(ctx, p, it) { selectedMovie = null } }
}

@Composable
fun MovieDetail(ctx: Context, p: Playlist, movie: StreamItem, onDismiss: () -> Unit) {
    var info by remember { mutableStateOf(mapOf<String, String>()) }
    var favs by remember { mutableStateOf(Prefs.favIds(ctx)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(movie.id) {
        if (p.type == SourceType.XTREAM) runCatching { XtreamClient(p).movieInfo(movie.id) }.onSuccess { info = it }
        runCatching { first.requestFocus() }
    }
    val key = "${movie.kind}-${movie.id}"
    val fav = key in favs
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = BgDark, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(.92f).heightIn(max = 760.dp)) {
            Row(Modifier.padding(22.dp)) {
                AsyncImage(model = info["cover"]?.takeIf { it.isNotBlank() } ?: movie.icon, contentDescription = movie.name,
                    contentScale = ContentScale.Crop, modifier = Modifier.width(260.dp).height(390.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF252B34)))
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(movie.name, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    val sub = listOf(info["releasedate"], info["genre"], info["duration"]).filter { !it.isNullOrBlank() }
                    if (sub.isNotEmpty()) Text(sub.joinToString(" | "), color = Cyan, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
                    if (!info["director"].isNullOrBlank()) Text("Yönetmen: " + info["director"], fontSize = 16.sp, color = Color.LightGray, modifier = Modifier.padding(top = 12.dp))
                    if (!info["actors"].isNullOrBlank()) Text("Oyuncular: " + info["actors"], fontSize = 15.sp, color = Color.LightGray, modifier = Modifier.padding(top = 6.dp))
                    if (!info["plot"].isNullOrBlank()) Text(info["plot"], fontSize = 16.sp, lineHeight = 24.sp, modifier = Modifier.padding(top = 14.dp))
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton("Oynat", { onDismiss(); playItem(ctx, p, movie) }, requester = first)
                        ActionButton("Harici oynatıcı", { onDismiss(); playExternal(ctx, streamUrl(p, movie), movie.name) })
                        ActionButton("İndir", { download(ctx, streamUrl(p, movie), movie.name) })
                        ActionButton(if (fav) "Favoriden çıkar" else "Favoriye ekle", {
                            favs = if (fav) favs - key else favs + key
                            Prefs.setFavIds(ctx, favs)
                        })
                        ActionButton("Kapat", onDismiss)
                    }
                }
            }
        }
    }
}

@Composable
fun ChannelListDialog(p: Playlist, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = BgDark, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(.95f).heightIn(max = 700.dp)) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Kanal Listesi", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    ActionButton("Kapat", onDismiss)
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.height(600.dp)) { SplitCatalog(p, StreamKind.LIVE, autoClose = onDismiss) }
            }
        }
    }
}

@Composable
fun LiveScreen(p: Playlist, onOpenChannels: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionButton("▶  Tüm Kanal Listesi", onOpenChannels, requester = first)
        Text("Film ve diziler: kumandayla üstteki menüden seçin", color = Color.Gray, fontSize = 15.sp)
    }
    Spacer(Modifier.height(22.dp))
    DashboardRows(p)
}

@Composable
fun HistoryScreen(p: Playlist) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var items by remember { mutableStateOf(Prefs.history(ctx)) }
    var sel by remember { mutableStateOf<StreamItem?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Text("Görüntülenim · Son izlenenler", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp))
    if (items.isEmpty()) { Text("Henüz izlenen bir yayın yok.", color = Color.Gray); return }
    LazyVerticalGrid(columns = GridCells.Adaptive(170.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
        items(items, key = { "${it.kind}-${it.id}" }) { item ->
            Column {
                PosterCard(item, { sel = item }, requester = if (item == items.first()) first else null)
                ActionButton("× Kaldır", {
                    Prefs.removeHistory(ctx, "${item.kind.name}|${item.id}"); items = Prefs.history(ctx)
                })
            }
        }
    }
    sel?.let { s ->
        if (s.kind == StreamKind.MOVIE || s.kind == StreamKind.SERIES) MovieDetail(ctx, p, s) { sel = null }
        else { playItem(ctx, p, s); sel = null }
    }
}

@Composable
fun CatalogScreen(p: Playlist, kind: StreamKind) {
    if (kind != StreamKind.SERIES) DashboardRows(p)
    Spacer(Modifier.height(30.dp))
    Text(if (kind == StreamKind.MOVIE) "Filmler" else "Diziler", fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    SplitCatalog(p, kind)
}

@Composable
private fun SplitCatalog(p: Playlist, kind: StreamKind, autoClose: (() -> Unit)? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var categories by remember { mutableStateOf<List<Category>>(emptyList()) }
    var items by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var selectedSeries by remember { mutableStateOf<StreamItem?>(null) }
    var selectedMovie by remember { mutableStateOf<StreamItem?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(p.id, kind, retry) {
        loading = true; error = ""
        runCatching {
            coroutineScope {
                val cats = async { Repo.categories(p, kind) }
                val all = async { kindItems(p, kind) }
                categories = applyCatPrefs(androidx.compose.ui.platform.LocalContext.current, kind, cats.await()); items = all.await()
            }
        }.onFailure { error = it.message ?: "İçerik yüklenemedi" }
        loading = false
        first.requestFocus()
    }
    if (loading && items.isEmpty()) Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) }
    if (error.isNotBlank()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(error, color = Accent, modifier = Modifier.weight(1f).padding(12.dp)); ActionButton("Tekrar Dene", { retry++ })
    }
    Row(Modifier.fillMaxWidth().height(470.dp)) {
        LazyColumn(Modifier.width(200.dp).fillMaxHeight()) {
            item { CategoryCard("Tümü", "", selected, { selected = "" }, first) }
            items(categories, key = { "cat-${it.id}" }) {
                CategoryCard(it.name, it.id, selected, { selected = it.id })
            }
        }
        Spacer(Modifier.width(18.dp))
        val filtered = items.filter { selected.isBlank() || it.categoryId == selected }
        if (kind == StreamKind.LIVE) {
            LaunchedEffect(filtered) { LiveCache.list = filtered }
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered, key = { "live-${it.id}-${it.url}" }) { item ->
                    ChannelCard(p, item, filtered.indexOf(item) + 1, filtered) { autoClose?.invoke() }
                }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val columnCount = when {
                    maxWidth > 1200.dp -> 6
                    maxWidth > 950.dp -> 5
                    maxWidth > 700.dp -> 4
                    maxWidth > 480.dp -> 3
                    else -> 2
                }
                LazyVerticalGrid(columns = GridCells.Fixed(columnCount), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
                    items(filtered, key = { "${kind}-${it.id}-${it.url}" }) { item ->
                        PosterCard(item, {
                            if (kind == StreamKind.SERIES && p.type == SourceType.XTREAM) selectedSeries = item
                            else selectedMovie = item
                        })
                    }
                }
            }
        }
    }
    selectedSeries?.let { SeriesDetail(ctx, p, it) { selectedSeries = null } }
    selectedMovie?.let { MovieDetail(ctx, p, it) { selectedMovie = null } }
}

@Composable
fun MovieDetail(ctx: Context, p: Playlist, movie: StreamItem, onDismiss: () -> Unit) {
    var info by remember { mutableStateOf(mapOf<String, String>()) }
    var favs by remember { mutableStateOf(Prefs.favIds(ctx)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(movie.id) {
        if (p.type == SourceType.XTREAM) runCatching { XtreamClient(p).movieInfo(movie.id) }.onSuccess { info = it }
        runCatching { first.requestFocus() }
    }
    val key = "${movie.kind}-${movie.id}"
    val fav = key in favs
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = BgDark, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(.92f).heightIn(max = 760.dp)) {
            Row(Modifier.padding(22.dp)) {
                AsyncImage(model = info["cover"]?.takeIf { it.isNotBlank() } ?: movie.icon, contentDescription = movie.name,
                    contentScale = ContentScale.Crop, modifier = Modifier.width(260.dp).height(390.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF252B34)))
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(movie.name, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    val sub = listOf(info["releasedate"], info["genre"], info["duration"]).filter { !it.isNullOrBlank() }
                    if (sub.isNotEmpty()) Text(sub.joinToString(" | "), color = Cyan, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
                    if (!info["director"].isNullOrBlank()) Text("Yönetmen: " + info["director"], fontSize = 16.sp, color = Color.LightGray, modifier = Modifier.padding(top = 12.dp))
                    if (!info["actors"].isNullOrBlank()) Text("Oyuncular: " + info["actors"], fontSize = 15.sp, color = Color.LightGray, modifier = Modifier.padding(top = 6.dp))
                    if (!info["plot"].isNullOrBlank()) Text(info["plot"], fontSize = 16.sp, lineHeight = 24.sp, modifier = Modifier.padding(top = 14.dp))
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton("Oynat", { onDismiss(); playItem(ctx, p, movie) }, requester = first)
                        ActionButton("Harici oynatıcı", { onDismiss(); playExternal(ctx, streamUrl(p, movie), movie.name) })
                        ActionButton(if (fav) "Favoriden çıkar" else "Favoriye ekle", {
                            favs = if (fav) favs - key else favs + key
                            Prefs.setFavIds(ctx, favs)
                        })
                        ActionButton("Kapat", onDismiss)
                    }
                }
            }
        }
    }
}

private fun applyCatPrefs(ctx: Context, kind: StreamKind, cats: List<Category>): List<Category> {
    val hidden = Prefs.hiddenCats(ctx)
    val order = Prefs.catOrder(ctx, kind.name)
    return cats.filterNot { hidden.contains(catKey(kind, it)) }
        .sortedBy { c -> order.indexOf(c.id).let { if (it < 0) 9999 else it } }
}
private fun catKey(kind: StreamKind, c: Category) = "${kind.name}:${c.id}"

/** Ayarlar > Kategoriler: gizle / göster, yukarı-aşağı sırala. */
@Composable
private fun CategoryManage(ctx: Context) {
    var kind by remember { mutableStateOf(StreamKind.LIVE) }
    var cats by remember { mutableStateOf<List<Category>>(emptyList()) }
    var hidden by remember { mutableStateOf(Prefs.hiddenCats(ctx)) }
    var loading by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(kind, version) {
        loading = true
        val p = Session.playlist ?: Prefs.playlists(ctx).firstOrNull()
        if (p != null) runCatching { Repo.categories(p, kind) }.onSuccess { cats = it }
        cats = applyCatPrefs(ctx, kind, cats)
        loading = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Kanal kategorilerini gizle / sırala", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(StreamKind.entries.toList()) { k ->
                ActionButton(if (k == kind) "● " + k.name else k.name, { kind = k })
            }
        }
        if (loading) CircularProgressIndicator(color = Cyan)
        cats.forEachIndexed { i, c ->
            val k = catKey(kind, c)
            val isHidden = hidden.contains(k)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FocusCard({
                    hidden = if (isHidden) hidden - k else hidden + k
                    Prefs.setHiddenCats(ctx, hidden)
                }, Modifier.weight(1f)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isHidden) "☐ " else "☑ ", color = if (isHidden) Color.Gray else Cyan, fontSize = 20.sp)
                        Text(c.name, color = if (isHidden) Color.Gray else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(8.dp))
                ActionButton("▲", {
                    if (i > 0) { val l = cats.toMutableList(); l.add(i - 1, l.removeAt(i)); cats = l
                        Prefs.setCatOrder(ctx, kind.name, l.map { it.id } + Prefs.catOrder(ctx, kind.name).filter { id -> l.none { it.id == id } }) }
                })
                Spacer(Modifier.width(6.dp))
                ActionButton("▼", {
                    if (i < cats.size - 1) { val l = cats.toMutableList(); l.add(i + 1, l.removeAt(i)); cats = l
                        Prefs.setCatOrder(ctx, kind.name, l.map { it.id } + Prefs.catOrder(ctx, kind.name).filter { id -> l.none { it.id == id } }) }
                })
            }
        }
        ActionButton("Tümünü göster", { hidden = hidden.filterNot { it.startsWith(kind.name + ":") }.toSet(); Prefs.setHiddenCats(ctx, hidden); version++ })
    }
}

@Composable
private fun CategoryCard(name: String, id: String, selected: String, onClick: () -> Unit, requester: FocusRequester? = null) {
    FocusCard(onClick, Modifier.fillMaxWidth().padding(bottom = 6.dp), requester) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected == id) Box(Modifier.width(3.dp).height(22.dp).background(Cyan))
            Spacer(Modifier.width(9.dp))
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (selected == id) Cyan else Color.White)
        }
    }
}

@Composable
private fun ChannelCard(p: Playlist, item: StreamItem, number: Int, list: List<StreamItem>, onPlayed: () -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    FocusCard({ playItem(ctx, p, item, list); onPlayed() }, Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%03d".format(number), color = Cyan, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Spacer(Modifier.width(14.dp))
            AsyncImage(model = item.icon, contentDescription = item.name, contentScale = ContentScale.Crop,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFF252B34)))
            Spacer(Modifier.width(14.dp))
            Column { Text(item.name, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(item.categoryId, color = Color.Gray, fontSize = 13.sp) }
        }
    }
}

@Composable
fun SeriesScreen(p: Playlist) { CatalogScreen(p, StreamKind.SERIES) }

@Composable
fun SeriesDetail(ctx: Context, p: Playlist, series: StreamItem, onDismiss: () -> Unit) {
    var seasons by remember { mutableStateOf<List<Season>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var season by remember { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    LaunchedEffect(retry) {
        loading = true; error = ""
        runCatching { Repo.seriesInfo(p, series) }.onSuccess {
            seasons = it; season = it.firstOrNull()?.number ?: 1
        }.onFailure { error = it.message ?: "Bölümler yüklenemedi" }
        loading = false
        first.requestFocus()
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = BgDark, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(.85f).heightIn(max = 680.dp)) {
            Column(Modifier.padding(24.dp)) {
                Text(series.name, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ActionButton("Kapat", onDismiss, requester = first)
                    Spacer(Modifier.width(14.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons, key = { it.number }) { s ->
                            ActionButton("Sezon ${s.number}", { season = s.number })
                        }
                    }
                }
                if (loading) Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) }
                if (error.isNotBlank()) Column {
                    Text(error, color = Accent)
                    ActionButton("Tekrar Dene", { retry++ })
                }
                if (!loading && error.isBlank() && seasons.isEmpty()) Text("Bu dizi için bölüm bulunamadı.", modifier = Modifier.padding(20.dp))
                LazyVerticalGrid(columns = GridCells.Adaptive(180.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 16.dp)) {
                    val eps = seasons.firstOrNull { it.number == season }?.episodes.orEmpty()
                    items(eps, key = { it.id }) { ep ->
                        FocusCard({
                            val intent = Intent(ctx, PlayerActivity::class.java)
                                .putExtra("url", UrlBuilder.series(p, ep)).putExtra("title", "${series.name} • S${ep.season} B${ep.ep} • ${ep.title}")
                                .putExtra("logo", ep.icon.ifBlank { series.icon }).putExtra("live", false).putExtra("category", "Dizi bölümü")
                            ctx.startActivity(intent)
                        }) { Column(Modifier.padding(16.dp)) {
                            Text("${ep.season}. Sezon • ${ep.ep}. Bölüm", color = Cyan, fontSize = 14.sp)
                            Text(ep.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 8.dp))
                        } }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(activation: Activation, onLogout: () -> Unit, branding: Branding) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var unlocked by remember { mutableStateOf(false) }
    if (!unlocked) {
        PinDialog("Ayarlar") { pin ->
            if (pin == Prefs.pin(ctx)) { unlocked = true; null } else "Hatalı PIN. Varsayılan PIN: 8876."
        }
    } else SettingsContent(ctx, activation, onLogout, branding)
}

@Composable
private fun PinDialog(title: String, onSubmit: (String) -> String?) {
    var old by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var dismiss by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    if (dismiss) return
    Dialog(onDismissRequest = { dismiss = true }) {
        Surface(color = BgDark, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                BrandedTextField("PIN", old, { old = it }, password = true, requester = first)
                if (error.isNotBlank()) Text(error, color = Accent)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("Onayla", {
                        error = onSubmit(old).also { msg ->
                            if (msg == null) dismiss = true else error = msg
                        } ?: ""
                    })
                    ActionButton("İptal", { dismiss = true })
                }
            }
        }
    }
}

@Composable
private fun SettingsContent(ctx: Context, activation: Activation, onLogout: () -> Unit, branding: Branding) {
    val unlockedKey = 1
    var tab by remember { mutableIntStateOf(0) }
    var changePin by remember { mutableStateOf(false) }
    val tabs = listOf("Hesap", "Kategoriler", "Şifre Değiştir", "Oynatıcı", "Hakkında")
    val firstTab = remember { FocusRequester() }
    LaunchedEffect(unlockedKey) { runCatching { firstTab.requestFocus() } }
    Column {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            items(tabs) { title -> ActionButton(title, { tab = tabs.indexOf(title) }, requester = if (tabs.indexOf(title) == 0) firstTab else null) }
        }
        Spacer(Modifier.height(24.dp))
        when (tab) {
            0 -> Column(Modifier.widthIn(max = 620.dp).verticalScroll(rememberScrollState())) {
                listOf("Üyelik adı" to activation.name, "Bitiş tarihi" to formatExpiry(activation.expires),
                    "MAC adresi" to DeviceIdentity.mac(ctx), "Versiyon" to BuildConfig.VERSION_NAME,
                    "Bağlantı türü" to if (activation.type == "xtream") "Xtream Codes" else "M3U",
                    "Panel" to activation.panel, "Kullanıcı adı" to activation.username,
                    "Bitiş tarihi" to formatExpiry(activation.expires)).forEach {
                    FocusCard({}) { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(it.first, color = Color.LightGray, fontSize = 16.sp)
                        Text(it.second.ifBlank { "Belirtilmemiş" }, fontSize = 23.sp)
                    } }
                }
                ActionButton("Hesaptan Çıkış Yap", onLogout)
            }
            1 -> CategoryManage(ctx)
            2 -> Column {
                Text("Ayar ekranı PIN'i", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Mevcut PIN'i değiştirerek uygulama ayarlarını koruyun.", color = Color.LightGray, modifier = Modifier.padding(vertical = 12.dp))
                val pinReq = remember { FocusRequester() }
                ActionButton("PIN Değiştir", { changePin = true }, requester = pinReq)
                LaunchedEffect(tab) { runCatching { pinReq.requestFocus() } }
            }
            3 -> Column {
                Text("Oynatıcı", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("ExoPlayer / Media3 1.4.1", fontSize = 22.sp, modifier = Modifier.padding(vertical = 12.dp))
                Text("HLS ve HTTP/HTTPS yayın desteği\nOtomatik oynatma ve hata sonrası tekrar deneme\nCanlı yayın için düşük gecikmeli tampon", lineHeight = 30.sp)
            }
            4 -> Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(branding, 72.dp)
                    Spacer(Modifier.width(18.dp))
                    Column {
                        Text(branding.appName, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("Sürüm ${BuildConfig.VERSION_NAME}", color = Color.LightGray, fontSize = 16.sp)
                    }
                }
                Text("Canlı TV, filmler ve diziler\nXtream Codes ve M3U desteği", fontSize = 19.sp,
                    lineHeight = 29.sp, modifier = Modifier.padding(vertical = 18.dp))
                Text("Aktivasyon API: ${Net.base}", color = Color.LightGray, fontSize = 14.sp)
            }
        }
    }
    if (changePin && tab == 2) {
        var new by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var old by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { first.requestFocus() }
        Dialog(onDismissRequest = { changePin = false }) {
            Surface(color = BgDark, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("PIN Değiştir", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    BrandedTextField("Eski PIN", old, { old = it }, password = true, requester = first)
                    BrandedTextField("Yeni PIN", new, { new = it }, password = true)
                    BrandedTextField("Yeni PIN tekrar", confirm, { confirm = it }, password = true)
                    if (error.isNotBlank()) Text(error, color = Accent)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionButton("Kaydet", {
                            if (old != Prefs.pin(ctx)) error = "Eski PIN hatalı."
                            else if (new.length < 4) error = "PIN en az 4 karakter olmalı."
                            else if (new != confirm) error = "Yeni PIN'ler eşleşmiyor."
                            else { Prefs.setPin(ctx, new); changePin = false }
                        })
                        ActionButton("İptal", { changePin = false })
                    }
                }
            }
        }
    }
}
