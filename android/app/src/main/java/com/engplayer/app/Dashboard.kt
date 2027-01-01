package com.engplayer.app
import androidx.compose.ui.input.key.onKeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.*

/* ---------- yardımcılar ---------- */

private suspend fun kindItems(p: Playlist, kind: StreamKind, ctx: Context? = null) =
    (if (p.type == SourceType.M3U) Repo.m3uByKind(p, kind) else Repo.all(p, kind)).let { l -> if (ctx != null) Prefs.chanFilter(ctx, l) else l }

internal fun formatExpiry(value: String): String {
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

fun playItem(ctx: Context, p: Playlist, item: StreamItem, list: List<StreamItem>? = null, startMs: Long = 0L) {
    if (item.kind == StreamKind.LIVE) {
        LiveCache.list = list?.takeIf { it.isNotEmpty() } ?: listOf(item)
        LiveCache.index = LiveCache.list.indexOf(item).coerceAtLeast(0)
    }
    val intent = Intent(ctx, PlayerActivity::class.java)
    intent.putExtra("url", streamUrl(p, item))
    intent.putExtra("title", item.name).putExtra("logo", item.icon)
    intent.putExtra("category", item.categoryId).putExtra("kind", item.kind.name).putExtra("streamItemId", item.id).putExtra("icon", item.icon)
    intent.putExtra("live", item.kind == StreamKind.LIVE)
    if (item.kind != StreamKind.LIVE) intent.putExtra("startMs", if (startMs > 0) startMs else Prefs.resumePos(ctx, item))
    if (p.type == SourceType.XTREAM) {
        intent.putExtra("xtream", true).putExtra("epgServer", p.server).putExtra("epgUser", p.username).putExtra("epgPass", p.password)
        if (item.kind == StreamKind.LIVE) intent.putExtra("streamId", item.id)
    }
    ctx.startActivity(intent)
}

internal fun applyCatPrefs(ctx: Context, kind: StreamKind, cats: List<Category>): List<Category> {
    val hidden = Prefs.hiddenCats(ctx)
    val order = Prefs.catOrder(ctx, kind.name)
    return cats.filterNot { hidden.contains(catKey(kind, it)) }
        .sortedBy { c -> order.indexOf(c.id).let { if (it < 0) 9999 else it } }
}
private fun catKey(kind: StreamKind, c: Category) = "${kind.name}:${c.id}"

enum class NavItem(val label: String) {
    LIVE("Canlı TV"), MOVIES("Filmler"), SERIES("Diziler"), ACCOUNTS("Hesaplarım"), HISTORY("Görüntülenim"), SETTINGS("Ayarlar"), EXIT("Çıkış")
}

/* ---------- ana ekran ---------- */

@Composable
fun DashboardScreen(branding: Branding, activation: Activation, onLogout: () -> Unit, onExit: () -> Unit, onSwitch: (Activation) -> Unit = {}, onAddAccount: () -> Unit = onLogout, onAdded: ((Activation) -> Unit)? = null) {
    val ctx = LocalContext.current
    val playlist = remember { Session.playlist ?: Prefs.playlists(ctx).firstOrNull() }
    var nav by remember { mutableStateOf(NavItem.LIVE) }
    var exit by remember { mutableStateOf(false) }
    var settingsKey by remember { mutableIntStateOf(0) }
    var addKey by remember { mutableIntStateOf(0) }
    val firstNav = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstNav.requestFocus() } }
    var expires by remember { mutableStateOf(activation.expires) }
    LaunchedEffect(activation.server, activation.username, activation.status) {
        if (activation.status != "active" || activation.type != "xtream" || expires.isNotBlank()) return@LaunchedEffect
        runCatching { XtreamClient(Playlist(1, "", SourceType.XTREAM, activation.server, activation.username, activation.password)).expiry() }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { e -> expires = e; Prefs.setActivation(ctx, activation.copy(expires = e)) }
    }
    BackHandler { if (addKey > 0) addKey = 0 else if (nav != NavItem.LIVE) nav = NavItem.LIVE else exit = true }
    var upd by remember { mutableStateOf<Update.Info?>(null) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(6000); runCatching { Update.check(ctx) }.getOrNull()?.let { upd = it } }

    var welcome by remember { mutableStateOf("") }
    LaunchedEffect(activation.status) {
        if (activation.status == "active" && activation.type == "xtream")
            runCatching { XtreamClient(Playlist(1, "", SourceType.XTREAM, activation.server, activation.username, activation.password)).welcome() }
                .getOrNull()?.let { welcome = it }
    }
    var showChannels by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    LaunchedEffect(playlist?.id, activation.status) {
        val p = playlist ?: return@LaunchedEffect
        if (activation.status != "active" || LiveCache.all.isNotEmpty()) return@LaunchedEffect
        if (Prefs.allPanels(ctx)) { if (LiveCache.curKey != "ALL") runCatching { Panels.loadLive(ctx, p) }; return@LaunchedEffect }
        if (LiveCache.restore(activation.server, activation.username)) return@LaunchedEffect
        runCatching {
            coroutineScope {
                val c = async { Repo.categories(p, StreamKind.LIVE) }
                val a = async { kindItems(p, StreamKind.LIVE, ctx) }
                LiveCache.cats = applyCatPrefs(ctx, StreamKind.LIVE, c.await()); LiveCache.all = a.await()
            }
            LiveCache.curKey = LiveCache.keyOf(activation.server, activation.username); LiveCache.save()
        }
    }
    fun playLive(list: List<StreamItem>) {
        if (list.isEmpty() || playlist == null) return
        val last = Prefs.history(ctx).firstOrNull { it.kind == StreamKind.LIVE }?.let { h -> list.indexOfFirst { it.name == h.name } } ?: -1
        val idx = if (last >= 0) last else 0
        LiveCache.list = list; LiveCache.index = idx
        playItem(ctx, playlist, list[idx], list)
    }

    if (activation.status == "suspended" || activation.status == "expired") {
        Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center) {
            Logo(branding, 90.dp); Spacer(Modifier.height(20.dp))
            Text(branding.appName, fontSize = 36.sp, fontWeight = FontWeight.Black)
            Text(if (activation.status == "expired") "Aboneliğinizin süresi doldu." else "Hesabınız askıya alındı.", color = Accent, fontSize = 28.sp)
            if (activation.message.isNotBlank()) Text(activation.message, fontSize = 20.sp)
            ActionButton("Çıkış Yap", onLogout, modifier = Modifier.padding(top = 16.dp))
        }
        if (exit) ExitDialog({ exit = false }, { exit = false; onExit() })
        return
    }
    if (playlist == null) {
        Column(Modifier.fillMaxSize().padding(40.dp)) { Text("Üyelik bilgileri bulunamadı.", fontSize = 28.sp); ActionButton("Çıkış Yap", onLogout) }
        return
    }

    val menuW = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 5.2f).dp.coerceIn(150.dp, 230.dp)
    Row(Modifier.fillMaxSize().background(BgDark)) {
        // SOL MENÜ
        Column(Modifier.width(menuW).fillMaxHeight().background(UiTheme.panel).padding(horizontal = 14.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, bottom = 26.dp)) {
                Logo(branding, 46.dp); Spacer(Modifier.width(10.dp))
                Text(branding.appName, fontWeight = FontWeight.Black, fontSize = 21.sp, color = White)
            }
            NavItem.entries.forEachIndexed { i, item ->
                key(item) {
                    FocusCard({
                        when (item) {
                            NavItem.EXIT -> exit = true
                            NavItem.SETTINGS -> { settingsKey++; nav = item }
                            NavItem.LIVE -> { nav = item; showChannels = true } // önce önizlemeli kanal listesi
                            else -> nav = item
                        }
                    }, Modifier.fillMaxWidth().padding(vertical = 4.dp), if (i == 0) firstNav else null, RoundedCornerShape(8.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(when (item) {
                                NavItem.LIVE -> Icons.Filled.LiveTv; NavItem.MOVIES -> Icons.Filled.Movie
                                NavItem.SERIES -> Icons.Filled.Tv; NavItem.HISTORY -> Icons.Filled.History
                                NavItem.ACCOUNTS -> Icons.Filled.SwitchAccount
                                NavItem.SETTINGS -> Icons.Filled.Settings; NavItem.EXIT -> Icons.Filled.ExitToApp
                            }, null, tint = if (nav == item) Cyan else Gray2)
                            Spacer(Modifier.width(12.dp))
                            Text(item.label, color = if (nav == item) Cyan else White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Panel: " + (activation.panel.ifBlank { activation.name }.ifBlank { activation.server.removePrefix("http://").removePrefix("https://").substringBefore(":") }.ifBlank { "Belirtilmemiş" }),
                color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Kullanıcı: " + activation.username.ifBlank { activation.name.ifBlank { "Misafir" } }, color = Gray2, fontSize = 13.sp)
            Text("Bitiş: " + formatExpiry(expires), color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            Text("Sürüm " + BuildConfig.VERSION_NAME, color = Gray2, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
        // SAĞ İÇERİK
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (welcome.isNotBlank()) welcome else "Hoş geldiniz", color = White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                if (playlist != null) ActionButton("🔍 Ara", { showSearch = true }, modifier = Modifier.padding(end = 14.dp))
                Text(clockText(), color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 14.dp))
                Text(dateText(), color = Gray2, fontSize = 16.sp)
            }
            when (nav) {
                NavItem.LIVE -> HomeRows(playlist, { showChannels = true }, { showChannels = true })
                NavItem.MOVIES -> CatalogScreen(playlist, StreamKind.MOVIE, onSwitch) { nav = NavItem.LIVE }
                NavItem.SERIES -> CatalogScreen(playlist, StreamKind.SERIES, onSwitch) { nav = NavItem.LIVE }
                NavItem.ACCOUNTS -> if (addKey > 0) key(addKey) {
                    AddAccountScreen({ addKey = 0 }) { a ->
                        // yeni hesap hemen açılır ama açılış hesabı (son seçilen) değişmez
                        if (a != activation) { onAdded?.invoke(a) ?: onSwitch(a) }
                    }
                } else AccountsScreen(activation, onSwitch, { addKey++ })
                NavItem.HISTORY -> HistoryScreen(playlist)
                NavItem.SETTINGS -> key(settingsKey) { SettingsScreen(activation, expires, onLogout, branding, onAddAccount) }
                NavItem.EXIT -> Unit
            }
        }
    }
    if (Prefs.deviceType(ctx).isBlank()) DeviceTypeDialog { t -> Prefs.setDeviceType(ctx, t) }
    upd?.let { UpdateDialog(it) { upd = null } }
    if (showChannels && playlist != null) ChannelListDialog(playlist, onPlay = { list, i -> LiveCache.list = list; LiveCache.index = i; playItem(ctx, playlist, list[i], list) }, onDismiss = { showChannels = false }, onPanelSwitch = onSwitch)
    if (showSearch && playlist != null) SearchDialog(playlist, { showSearch = false }, when (nav) { NavItem.LIVE -> StreamKind.LIVE; NavItem.MOVIES -> StreamKind.MOVIE; NavItem.SERIES -> StreamKind.SERIES; else -> null })
    if (exit) ExitDialog({ exit = false }, { exit = false; onExit() })
}

@Composable
private fun DeviceTypeDialog(onPick: (String) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    AlertDialog(onDismissRequest = {}, title = { Text("Hangi cihazdasınız?") },
        text = { Text("Ekran düzeni cihaza göre ayarlanır. Sonra Ayarlar'dan değiştirebilirsiniz.") },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton("📺 TV", { onPick("tv") }, requester = first)
                ActionButton("📱 Telefon", { onPick("phone") })
                ActionButton("▭ Tablet", { onPick("tablet") })
            }
        })
}

@Composable
private fun clockText() = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
private fun dateText() = java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date())

/** Ana ekran: Yeni Eklenen Filmler / Diziler + Canlı TV listesi */
@Composable
private fun HomeRows(p: Playlist, onOpenChannels: () -> Unit, onPlayLive: () -> Unit) {
    val ctx = LocalContext.current
    var movies by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var series by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var selM by remember { mutableStateOf<StreamItem?>(null) }
    var selS by remember { mutableStateOf<StreamItem?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(retry) {
        loading = true; error = ""
        runCatching {
            coroutineScope {
                val m = async { Panels.items(ctx, p, StreamKind.MOVIE) }
                val s = async { Panels.items(ctx, p, StreamKind.SERIES) }
                movies = m.await().sortedByDescending { it.id }.take(20); series = s.await().sortedByDescending { it.id }.take(20)
            }
        }.onFailure { error = Panels.shortName(p) + " paneli: " + (it.message ?: "İçerik yüklenemedi") }
        loading = false
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 26.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton("▶  Canlı TV", onPlayLive, requester = first)
                ActionButton("☰  Kanal Listesi", onOpenChannels)
                ActionButton("↻  Yenile", { retry++ })
            }
            if (error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Liste yüklenemedi: $error", color = Accent, modifier = Modifier.weight(1f))
                ActionButton("Tekrar Dene", { retry++ })
            }
        }
        item {
            Column {
                Text("Yeni Eklenen Filmler", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                if (movies.isEmpty()) Text(if (loading) "Filmler yükleniyor…" else "Film bulunamadı", color = Gray2, fontSize = 18.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(movies, key = { "m${it.id}" }) { m -> PosterCard(m, { selM = m }, modifier = Modifier.width(140.dp)) }
                }
            }
        }
        item {
            Column {
                Text("Yeni Eklenen Diziler", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                if (series.isEmpty()) Text(if (loading) "Diziler yükleniyor…" else "Dizi bulunamadı", color = Gray2, fontSize = 18.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(series, key = { "s${it.id}" }) { x -> PosterCard(x, { selS = x }, modifier = Modifier.width(140.dp)) }
                }
            }
        }
    }
    selM?.let { MovieDetail(ctx, Panels.resolve(it, p), it) { selM = null } }
    selS?.let { SeriesDetail(ctx, Panels.resolve(it, p), it) { selS = null } }
}

/** Son önizlenen/oynatılan canlı kanal. */
object LastPreview { var id: Long = -1L }

@Composable
fun ChannelListDialog(p: Playlist, onPlay: (List<StreamItem>, Int) -> Unit, onDismiss: () -> Unit, onPanelSwitch: (Activation) -> Unit = {}) {
    var selCat by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    // son seçilen panel hatırlanır; geçersizse (hesap silindi) tümü
    var pf by remember { mutableStateOf(Prefs.livePanel(ctx).takeIf { Panels.map.containsKey(it) } ?: "") }
    LaunchedEffect(pf) { Prefs.setLivePanel(ctx, pf) }
    var loading by remember { mutableStateOf(LiveCache.all.isEmpty()) }
    var diskDone by remember { mutableStateOf(LiveCache.all.isNotEmpty()) }
    // diskteki son liste ARKA PLANDA okunur (büyük listelerde ekran donmasın); ağdan güncelleme arka planda
    LaunchedEffect(Unit) {
        if (LiveCache.all.isEmpty()) {
            val (items, cats0) = withContext(Dispatchers.IO) {
                DiskCache.loadItems(ctx, "PK2:items:LIVE") to DiskCache.loadCats(ctx, "PK2:cats:LIVE")
            }
            if (items != null) {
                LiveCache.all = items
                cats0?.let { LiveCache.cats = it }
                // diskteki liste geçerli: açılışta ağdan yeniden çekilmesin
                LiveCache.curKey = if (Prefs.allPanels(ctx)) "ALL" else LiveCache.keyOf(p.server, p.username); LiveCache.save()
            }
        }
        diskDone = true; if (LiveCache.all.isEmpty()) loading = true
    }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        if (!diskDone) return@LaunchedEffect
        if (LiveCache.all.isEmpty() || (Prefs.allPanels(ctx) && LiveCache.curKey != "ALL")) {
            loading = LiveCache.all.isEmpty(); if (!loading) delay(1500) // liste gösterildikten sonra arka planda güncelle
            runCatching {
                if (Prefs.allPanels(ctx)) Panels.loadLive(ctx, p) else {
                    coroutineScope {
                        val c = async { Repo.categories(p, StreamKind.LIVE) }
                        val a = async { kindItems(p, StreamKind.LIVE, ctx) }
                        LiveCache.cats = applyCatPrefs(ctx, StreamKind.LIVE, c.await()); LiveCache.all = a.await()
                    }
                    LiveCache.curKey = LiveCache.keyOf(p.server, p.username); LiveCache.save()
                }
            }
            loading = false
        }
    }
    val filtered = remember(selCat, pf, LiveCache.all) {
        LiveCache.all.filter { (pf.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == pf }) && (selCat.isBlank() || it.categoryId == selCat) }
    }
    // -1 = henüz önizleme yok: kategori değişince kanal KENDİLİĞİNDEN başlamaz, odak 2. kanaldadır
    var previewIdx by remember(selCat, pf) { mutableIntStateOf(-1) }
    val startIdx = if (filtered.size > 1) 1 else 0 // ilk kanal (tanıtım) atlanır
    val startFr = remember(selCat, pf) { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(selCat, pf) { delay(120); runCatching { startFr.requestFocus() } }
    var picked by remember(selCat, pf) { mutableIntStateOf(-1) } // OK ile seçilen kanal; 2. OK tam ekran
    // tam ekrandan geri dönünce aynı kanal önizlemede devam eder
    LaunchedEffect(Unit) {
        val i = filtered.indexOfFirst { it.id == LastPreview.id }
        if (i >= 0 && previewIdx < 0) { previewIdx = i; picked = i }
    }
    LaunchedEffect(filtered) { if (previewIdx >= filtered.size) previewIdx = 0; picked = -1 }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val dmD = LocalContext.current.resources.displayMetrics
        Surface(color = SheetBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.size((dmD.widthPixels / dmD.density).dp, (dmD.heightPixels / dmD.density).dp)) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.width((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 5.2f).dp.coerceIn(150.dp, 230.dp)).fillMaxHeight()) {
                    val baseP = remember(LiveCache.all, pf) { LiveCache.all.filter { pf.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == pf } } }
                    val cnt = remember(baseP) { baseP.groupingBy { it.categoryId }.eachCount() }
                    Text("Kategoriler", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(bottom = 8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        item { CatRow("Tüm Kanallar", "", selCat, { selCat = "" }, null, baseP.size) }
                        val catsOv = LiveCache.cats.filter { c -> Panels.ownerKeyCat(c.id).let { k -> (pf.isBlank() || k.isBlank() || k == pf) && (k.isBlank() || (cnt[c.id] ?: 0) > 0) } }
                        items(catsOv, key = { it.id }) { c -> CatRow(c.name, c.id, selCat, { selCat = c.id }, null, cnt[c.id] ?: 0) }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (Prefs.allPanels(ctx)) PanelChips(pf, { k -> pf = k; selCat = ""; if (k.isNotBlank() && k != Panels.key(p)) Panels.activationFor(ctx, k)?.let { a ->
                        Prefs.setLivePanel(ctx, k); Prefs.setBootKey(ctx, Panels.accountKey(a)) } })
                    Text("Kanallar (${filtered.size})  ·  OK: ön izle  ·  2. OK: tam ekran", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
                    if (loading) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = Cyan); Spacer(Modifier.width(10.dp)); Text("Kanallar yükleniyor…") }
                    else if (LiveCache.all.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) { Text("Kanallar yüklenemedi", color = Accent, modifier = Modifier.weight(1f)); ActionButton("Tekrar Dene", { retry++ }) }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        itemsIndexed(filtered, key = { i, it -> "${it.id}-$i" }) { i, ch ->
                            var mf by remember { mutableStateOf(false) }
                            FocusCard({ if (picked == i) onPlay(filtered, i) else { picked = i; previewIdx = i; LastPreview.id = ch.id } }, Modifier.fillMaxWidth().then(if (i == (if (previewIdx >= 0) previewIdx else startIdx)) Modifier.focusRequester(startFr) else Modifier).onFocusChanged { mf = it.isFocused }, null, RoundedCornerShape(6.dp)) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("%04d".format(i + 1), color = Cyan, fontWeight = FontWeight.Bold, modifier = Modifier.width(56.dp))
                                    AsyncImage(model = ch.icon, contentDescription = ch.name, contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(4.dp)).background(UiTheme.panelSoft))
                                    Spacer(Modifier.width(10.dp))
                                    Text(if (ParentalLock.isLocked(ch)) "🔒 " + ch.name else ch.name, maxLines = 1,
                                        modifier = if (previewIdx == i || mf) Modifier.weight(1f).basicMarquee(initialDelayMillis = 600, repeatDelayMillis = 1800) else Modifier.weight(1f),
                                        color = if (previewIdx == i) Cyan else White, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
                // kategori değişince oynayan kanal önizlemede DEVAM eder (yalnız liste değişir)
                val pvCh = filtered.getOrNull(previewIdx) ?: (LiveCache.list.getOrNull(LiveCache.index)?.takeIf { it.id == LastPreview.id } ?: LiveCache.all.firstOrNull { it.id == LastPreview.id })
                PreviewPane(p, pvCh, previewIdx + 1, filtered.size, Modifier.weight(1.9f).fillMaxHeight()) { ch ->
                    val i = filtered.indexOf(ch); if (i >= 0) onPlay(filtered, i)
                }
            }
        }
    }
}

@Composable
private fun CatRow(name: String, id: String, selected: String, onClick: () -> Unit, requester: FocusRequester? = null, count: Int = -1) {
    FocusCard(onClick, Modifier.fillMaxWidth(), requester, RoundedCornerShape(6.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected == id) Box(Modifier.width(3.dp).height(20.dp).background(Cyan))
            Spacer(Modifier.width(9.dp))
            val pnC = Panels.ownerShortCat(id)
            val disp = if (pnC.isNotBlank() && name.startsWith(pnC + " · ")) name.removePrefix(pnC + " · ") else name
            if (pnC.isNotBlank()) Text(pnC, color = UiTheme.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1,
                modifier = Modifier.background(Cyan, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            Spacer(Modifier.width(6.dp))
            Text(disp, maxLines = 1, color = if (selected == id) Cyan else White, fontSize = 15.sp,
                modifier = Modifier.weight(1f).basicMarquee(initialDelayMillis = 900, repeatDelayMillis = 2200))
            if (count >= 0) Text(count.toString(), color = if (selected == id) Cyan else Color(0xFF9AA4B2), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun ChannelRow(p: Playlist, ch: StreamItem, number: Int, list: List<StreamItem>, selected: Boolean,
                       onFocus: () -> Unit, requester: FocusRequester?, onPlay: () -> Unit) {
    val m = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() }
    FocusCard(onPlay, m, requester, RoundedCornerShape(6.dp)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%03d".format(number), color = Cyan, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.width(52.dp))
            AsyncImage(model = ch.icon, contentDescription = ch.name, contentScale = ContentScale.Crop,
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(5.dp)).background(UiTheme.panelSoft))
            Spacer(Modifier.width(12.dp))
            Text(ch.name, fontSize = 17.sp, maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f).basicMarquee(initialDelayMillis = 900, repeatDelayMillis = 2200))
        }
    }
}

@Composable
internal fun PreviewPane(p: Playlist, ch: StreamItem?, number: Int, total: Int, modifier: Modifier, onPlay: (StreamItem) -> Unit) {
    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var epgLoading by remember { mutableStateOf(false) }
    LaunchedEffect(ch?.id) {
        epg = emptyList()
        val c = ch ?: return@LaunchedEffect
        epgLoading = true
        delay(400)
        runCatching { Repo.epg(Panels.resolve(c, p), c) }.onSuccess { epg = it }
        epgLoading = false
    }
    val ctx = LocalContext.current
    val lifecycle = ctx as? LifecycleOwner
    val curUrl = remember(ch, p) { ch?.let { streamUrl(Panels.resolve(it, p), it) } ?: "" }
    val player = remember {
        // tam ekrandan dönen aynı yayın ise oynatıcı devralınır (yeniden bağlanma yok)
        PlayerHandoff.take(curUrl) ?: ExoPlayer.Builder(ctx).build().also { PlayerHandoff.register(it) }.apply {
            volume = if (Prefs.previewSound(ctx)) 1f else 0f; repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(android.net.Uri.EMPTY)); clearMediaItems()
            // küçük önizleme penceresi: en fazla 720p (kasmasın)
            // TV box: önizleme penceresi, kategorilerde gezinirken kasmaması için 540p
            runCatching { trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(960, 540).setMaxVideoFrameRate(30).build() }
        }
    }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var pErr by remember { mutableStateOf("") }
    var pState by remember { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                pErr = e.errorCodeName + ": " + (e.message ?: "")
                if (retry < 3) scope.launch { delay(1500); retry++ } }
            override fun onPlaybackStateChanged(st: Int) { pState = st; if (st == 3) pErr = "" }
        }
        player.addListener(l); onDispose { player.removeListener(l); PlayerHandoff.unregister(player); PlayerHandoff.give(player) }
    }
    DisposableEffect(lifecycle) {
        val lc = lifecycle?.lifecycle
        val o = LifecycleEventObserver { _, ev -> when (ev) {
            // tam ekran devraldıysa duraklatma (siyah ekran olmasın)
            Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> if (!PlayerHandoff.isClaimed(player)) player.pause()
            Lifecycle.Event.ON_RESUME -> player.play(); else -> {} } }
        lc?.addObserver(o); onDispose { lc?.removeObserver(o) }
    }
    LaunchedEffect(ch?.id, p, retry) {
        val c = ch ?: run { player.pause(); player.clearMediaItems(); return@LaunchedEffect }
        delay(250) // hızlı geçişte yalnız son seçilen kanal hazırlanır
        val u = curUrl
        if (retry == 0 && PlayerHandoff.mediaId(player) == u && player.playbackState != androidx.media3.common.Player.STATE_IDLE) {
            runCatching { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setMaxVideoSize(960, 540).setMaxVideoFrameRate(30).build() }
            player.volume = if (Prefs.previewSound(ctx)) 1f else 0f; player.playWhenReady = true; return@LaunchedEffect
        }
        runCatching {
            val mime = if (u.contains(".m3u8", true) || u.contains("type=m3u", true)) androidx.media3.common.MimeTypes.APPLICATION_M3U8 else null
            pErr = ""; pState = 0
            player.setMediaItem(MediaItem.Builder().setUri(u).setMediaId(u).setMimeType(mime).build()) // eski yayın hemen bırakılır
            player.prepare(); player.playWhenReady = true
        }
    }
    Column(modifier.background(UiTheme.panel, RoundedCornerShape(10.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ÖN İZLEME", color = Gray2, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(when { pErr.isNotBlank() -> "⚠ " + pErr.take(90); pState == 3 -> "● Oynatılıyor"; pState == 2 -> "… Yükleniyor"; pErr.isNotBlank() -> "⚠ Hata"; else -> "… Bağlanıyor" },
                color = if (pErr.isNotBlank()) Color(0xFFFF8A80) else Cyan, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        if (ch == null) { Text("Kanal seçin", color = Gray2); return@Column }
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { v -> (android.view.LayoutInflater.from(v).inflate(R.layout.pv_texture, null) as PlayerView).apply { useController = false; resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT } },
                update = { if (it.player !== player) it.player = player }, modifier = Modifier.fillMaxSize())
            Text("%03d".format(number), color = White, fontSize = 13.sp, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = ch.icon, contentDescription = ch.name, contentScale = ContentScale.Fit,
                    modifier = Modifier.size(40.dp, 30.dp).clip(RoundedCornerShape(4.dp)).background(White))
                Spacer(Modifier.width(10.dp))
                Text(ch.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.weight(1f).basicMarquee(initialDelayMillis = 900, repeatDelayMillis = 2200))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Yayın akışı", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        if (epgLoading) Text("Yükleniyor…", color = Gray2)
        else if (epg.isEmpty()) Text("Rehber bilgisi yok", color = Gray2, fontSize = 14.sp)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            epg.take(5).forEach { e ->
                val now = runCatching { val st = e.start.trim().toLong(); System.currentTimeMillis() / 1000 in st..(e.end.trim().toLongOrNull() ?: st) }.getOrDefault(false)
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    Text(clockOf(e.start), color = if (now) Cyan else Gray2, fontSize = 14.sp, modifier = Modifier.width(52.dp))
                    Text(e.title, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (now) White else Color(0xFFDDDDDD),
                        fontWeight = if (now) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                    if (now) Text("ŞİMDİ", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Cyan, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Gray2.copy(alpha = .3f)))
            }
        }
    }
}

private fun clockOf(epoch: String): String = runCatching {
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(epoch.trim().toLong() * 1000L))
}.getOrDefault("--:--")

/* ---------- filmler / diziler ---------- */

@Composable
fun CatalogScreen(p: Playlist, kind: StreamKind, onSwitch: (Activation) -> Unit = {}, onBack: () -> Unit = {}) {
    val ctx = LocalContext.current
    var categories by remember { mutableStateOf<List<Category>>(emptyList()) }
    var items by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    // panel seçimi canlı ile ortak: açılışta aynı panel
    var pf by remember { mutableStateOf(Prefs.livePanel(ctx).takeIf { Panels.map.containsKey(it) } ?: "") }
    LaunchedEffect(pf) { Prefs.setLivePanel(ctx, pf) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var movie by remember { mutableStateOf<StreamItem?>(null) }
    var series by remember { mutableStateOf<StreamItem?>(null) }
    val first = remember { FocusRequester() }
    var fixedOnce by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(kind, retry) {
        loading = true; error = ""
        runCatching {
            coroutineScope {
                // birleştir AÇIK: tüm panellerin film/dizileri (panel etiketli); KAPALI: yalnız aktif panel
                val allP = Prefs.allPanels(ctx)
                val c = async { if (allP) Panels.categories(ctx, p, kind) else Repo.categories(p, kind) }
                val a = async { if (allP) Panels.rawItems(ctx, p, kind) else kindItems(p, kind, ctx) }
                categories = if (allP) c.await() else applyCatPrefs(ctx, kind, c.await()); items = a.await()
                // birleştir açık ama liste tek panelden gelmiş (eski önbellek): at, ağdan yeniden çek
                if (allP && !fixedOnce && items.isNotEmpty() && Panels.map.size > 1 &&
                    items.map { Panels.ownerKey(it) }.filter { it.isNotBlank() }.distinct().size < 2) {
                    fixedOnce = true; Panels.invalidate(kind); LiveCache.cats = emptyList()
                    categories = Panels.categories(ctx, p, kind); items = Panels.rawItems(ctx, p, kind)
                }
            }
        }.onFailure { error = Panels.shortName(p) + " paneli: " + (it.message ?: "İçerik yüklenemedi") }
        loading = false
        runCatching { first.requestFocus() }
    }
    val favs = Prefs.favIds(ctx)
    val shown = remember(items, selected, pf) {
        items.filter { (pf.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == pf }) && (selected.isBlank() || it.categoryId == selected) }
    }
    // favoriler listenin en üstünde ayrı gösterilir; "★ Favorilerim" seçilirse yalnız favoriler
    // favoriler: kayıtlı favori listesinden (afiş/URL korunur); başka panelden eklenmiş favori de görünür ve o panelden açılır
    val favShown = remember(shown, favs, items, pf) { Prefs.favItems(ctx).filter { f -> f.kind == kind &&
            Panels.ownerKey(f).let { k -> pf.isBlank() || k.isBlank() || k == pf } }
        .map { f -> items.firstOrNull { it.id == f.id && it.kind == f.kind }?.let { it.copy(icon = it.icon.ifBlank { f.icon }, url = it.url.ifBlank { f.url }) } ?: f }
        .distinctBy { it.id } }
    // son izlenen film/diziler (en yeni başta, en fazla 30)
    val recentShown = remember(items, pf, selected) { Prefs.history(ctx).filter { it.kind == kind }.let { h ->
        h.mapNotNull { x -> items.firstOrNull { it.id == x.id } ?: x }.distinctBy { it.id }
            .filter { pf.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == pf } }.take(30) } }
    val filtered = remember(shown, favShown, selected, recentShown) {
        when (selected) {
            FAV_CAT -> favShown
            RECENT_CAT -> recentShown
            else -> favShown + shown.filterNot { "${it.kind}-${it.id}" in favs }
        }
    }
    val cntShown = remember(shown) { shown.groupingBy { it.categoryId }.eachCount() }
    val catsShown = remember(categories, pf, cntShown) { categories.filter { Panels.ownerKeyCat(it.id).let { k -> (pf.isBlank() || k.isBlank() || k == pf) && (k.isBlank() || (cntShown[it.id] ?: 0) > 0) } } }
    val title = if (kind == StreamKind.MOVIE) "FİLMLER" else "DİZİLER"
    val catW = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 5.2f).dp.coerceIn(150.dp, 230.dp)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.width(catW).fillMaxHeight()) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 10.dp, bottom = 10.dp))
            LazyColumn(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { CatRow("★ Favorilerim (${favShown.size})", FAV_CAT, selected, { selected = FAV_CAT }, first) }
                item { CatRow("⟲ Son İzlenenler (${recentShown.size})", RECENT_CAT, selected, { selected = RECENT_CAT }) }
                item { CatRow("Tümü", "", selected, { selected = "" }, null, shown.size) }
                items(catsShown, key = { it.id }) { c -> CatRow(c.name, c.id, selected, { selected = c.id }, null, cntShown[c.id] ?: 0) }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${filtered.size} içerik", fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp, bottom = 8.dp))
                ActionButton("← Geri", onBack)
            }
            if (!Prefs.allPanels(ctx)) {
                var merged by remember { mutableStateOf(Prefs.allPanels(ctx)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Yalnızca tek panel gösteriliyor. Tüm panelleri birleştirmek için bas:", color = Color(0xFFFFD54F), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    ActionButton("Tüm panelleri birleştir", { Prefs.setAllPanels(ctx, true); merged = true; Panels.reset()
                        LiveCache.all = emptyList(); LiveCache.cats = emptyList(); LiveCache.curKey = ""; pf = ""; selected = ""; retry++ })
                }
            }
            PanelChips(pf, { k ->
                if (Prefs.allPanels(ctx)) {
                    pf = k; selected = ""; if (k.isNotBlank() && k != Panels.key(p)) Panels.activationFor(ctx, k)?.let { a ->
                        Prefs.setLivePanel(ctx, k); Prefs.setBootKey(ctx, Panels.accountKey(a)) }
                } else if (k.isNotBlank() && k != Panels.key(p)) {
                    Panels.activationFor(ctx, k)?.let { a -> Prefs.setBootKey(ctx, Panels.accountKey(a)); onSwitch(a) }
                }
            })
            if (loading) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Cyan); Spacer(Modifier.width(12.dp)); Text("İçerik yükleniyor… (büyük listeler 30–60 sn sürebilir)")
            }
            if (error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, color = Accent, modifier = Modifier.weight(1f)); ActionButton("Tekrar Dene", { retry++ })
            }
            // bir ekranda 2 sıra x 4 afiş (8 içerik)
            val ph2 = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.34f
            LazyVerticalGrid(columns = GridCells.Fixed(4), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize().padding(start = 4.dp)) {
                itemsIndexed(filtered, key = { i, it -> "${it.id}-${it.url}-$i" }) { i, item ->
                    Box {
                        PosterCard(item, { if (kind == StreamKind.SERIES && p.type == SourceType.XTREAM) series = item else movie = item }, posterHeight = ph2)
                        val pn0 = Panels.ownerName(item)
                        val pk0 = Panels.ownerKey(item)
                        if (i < favShown.size && selected != FAV_CAT)
                            Text("★ Favoriler", color = UiTheme.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).background(Cyan, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                        // panel adı: her zaman afişin üstünde mavi rozet; başka panel ise tıklayınca o panele geçer
                        if (pk0.isNotBlank() && pn0.isNotBlank())
                            FocusCard({ if (pk0 != Panels.key(p)) { pf = pk0; selected = ""; Panels.activationFor(ctx, pk0)?.let { a0 ->
                                            Prefs.setLivePanel(ctx, pk0); Prefs.setBootKey(ctx, Panels.accountKey(a0)) } } },
                                Modifier.align(Alignment.TopEnd).padding(6.dp), null, RoundedCornerShape(6.dp)) {
                                Text((if (pk0 != Panels.key(p)) "➜ " else "") + pn0, color = UiTheme.onAccent, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.background(Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 4.dp))
                            }
                    }
                }
            }
        }
    }
    movie?.let { m -> MovieDetail(ctx, Panels.resolve(m, p), m) { movie = null } }
    series?.let { s -> SeriesDetail(ctx, Panels.resolve(s, p), s) { series = null } }
}

/* ---------- arama (canlı / film / dizi) ---------- */

@Composable
fun SearchDialog(p: Playlist, onDismiss: () -> Unit, startKind: StreamKind? = StreamKind.LIVE) {
    val ctx = LocalContext.current
    // hangi bölümden açıldıysa o bölümde aranır; null = Tümü (canlı + dizi + film)
    var kind by remember { mutableStateOf<StreamKind?>(startKind) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val fieldReq = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { fieldReq.requestFocus() } }
    // listeler tür başına bellekte tutulur (canlı zaten önceden yüklenmiş olabilir)
    val cache = remember { mutableStateMapOf<StreamKind, List<StreamItem>>() }
    if (LiveCache.all.isNotEmpty()) cache[StreamKind.LIVE] = LiveCache.all
    LaunchedEffect(kind) {
        val k0 = kind
        if (k0 != null) {
            if (cache[k0].isNullOrEmpty()) {
                loading = true; error = ""
                runCatching { Panels.items(ctx, p, k0) }.onSuccess { cache[k0] = it }.onFailure { error = it.message ?: "Liste yüklenemedi" }
                loading = false
            }
        } else if (StreamKind.values().any { cache[it].isNullOrEmpty() }) {
            // Tümü: eksik listeler (dizi + film) paralel indirilir
            loading = true; error = ""
            coroutineScope {
                StreamKind.values().map { k -> async {
                    if (cache[k].isNullOrEmpty()) runCatching { Panels.items(ctx, p, k) }.onSuccess { cache[k] = it }.onFailure { error = it.message ?: "Liste yüklenemedi" }
                } }.forEach { it.await() }
            }
            loading = false
        }
    }
    val q = query.trim().lowercase()
    val all = if (kind == null) listOf(StreamKind.LIVE, StreamKind.SERIES, StreamKind.MOVIE).flatMap { cache[it].orEmpty() } else cache[kind].orEmpty()
    val results = remember(q, all) { if (q.isBlank()) emptyList() else all.filter { it.name.lowercase().contains(q) }.take(200) }
    var movie by remember { mutableStateOf<StreamItem?>(null) }
    var series by remember { mutableStateOf<StreamItem?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = SheetBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(.92f).fillMaxHeight(.88f)) {
            Column(Modifier.padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton((if (kind == StreamKind.LIVE) "● " else "") + "Canlı", { kind = StreamKind.LIVE })
                    ActionButton((if (kind == StreamKind.MOVIE) "● " else "") + "Filmler", { kind = StreamKind.MOVIE })
                    ActionButton((if (kind == StreamKind.SERIES) "● " else "") + "Diziler", { kind = StreamKind.SERIES })
                    Spacer(Modifier.weight(1f))
                    ActionButton((if (kind == null) "● " else "") + "Tümü", { kind = null })
                }
                Spacer(Modifier.height(10.dp))
                BrandedTextField("Kanal / film / dizi adı", query, { query = it }, placeholder = "ör. TRT, bein, Yargı", requester = fieldReq)
                Spacer(Modifier.height(10.dp))
                when {
                    loading -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = Cyan); Spacer(Modifier.width(10.dp)); Text("Liste yükleniyor… (büyük listeler 30–60 sn sürebilir)") }
                    error.isNotBlank() -> Text("Liste yüklenemedi: $error", color = Accent)
                    q.isBlank() -> Text("Yazmaya başlayın; kumandayla klavyeden arayın.", color = Gray2)
                    results.isEmpty() -> Text("Sonuç bulunamadı.", color = Gray2)
                    else -> Text("${results.size} sonuç", color = Cyan, fontSize = 14.sp)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                    items(results, key = { "${it.kind}-${it.id}-${it.url}" }) { item ->
                        FocusCard({
                            when (item.kind) {
                                StreamKind.LIVE -> { onDismiss(); playItem(ctx, Panels.resolve(item, p), item, results) }
                                StreamKind.MOVIE -> movie = item
                                StreamKind.SERIES -> series = item
                            }
                        }, Modifier.fillMaxWidth(), null, RoundedCornerShape(6.dp)) {
                            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (item.icon.isNotBlank()) AsyncImage(model = item.icon, contentDescription = null,
                                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(4.dp)))
                                Spacer(Modifier.width(10.dp))
                                Text(item.name, color = White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                val pnS = Panels.ownerName(item)
                                Text(when (item.kind) { StreamKind.LIVE -> "CANLI"; StreamKind.SERIES -> "DİZİ"; else -> "FİLM" },
                                    color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                if (pnS.isNotBlank()) Text("● " + pnS, color = UiTheme.onAccent, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1,
                                    modifier = Modifier.padding(start = 10.dp).background(Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
                Row { ActionButton("Kapat", onDismiss) }
            }
        }
    }
    // çoklu panel: sonuç kendi panelinden açılır (ilk panel değil)
    movie?.let { m -> val mp = Panels.resolve(m, p); MovieDetail(ctx, mp, m) { movie = null } }
    series?.let { x -> val sp = Panels.resolve(x, p); SeriesDetail(ctx, sp, x) { series = null } }
}

/* ---------- hesaplarım (çoklu hesap geçişi) ---------- */

@Composable
fun AddAccountScreen(onBack: () -> Unit, onDone: (Activation) -> Unit) {
    val ctx = LocalContext.current
    val mac = remember { DeviceIdentity.mac(ctx) }
    val site = Prefs.branding(ctx)?.siteUrl ?: ""
    remember(site) { ActivationQrPayload.setSite(site) }
    val qr = remember(mac, site) { activationQr(mac) }
    var mode by remember { mutableIntStateOf(if (BuildConfig.PHONE) 2 else 0) } // 0 = seçim, 1 = QR, 2 = manuel
    var state by remember { mutableStateOf(Activation()) }
    var error by remember { mutableStateOf("") }
    BackHandler { if (mode != 0) mode = 0 else onBack() }
    // QR modunda: cihazda zaten kayıtlı hesap hemen kapatmasın; YENİ bir giriş beklenir
    var baseline by remember { mutableStateOf<String?>(null) }
    fun sig(a: Activation) = listOf(a.type, a.server, a.username, a.password, a.url).joinToString("|")
    LaunchedEffect(mode) {
        if (mode != 1) return@LaunchedEffect
        baseline = null
        val first0 = runCatching { ActivationApi.check(ctx, mac) }.getOrNull()
        state = first0 ?: Activation(); error = ""
        baseline = first0?.let { sig(it) }
        delay(1500)
        while (isActive) {
            runCatching { ActivationApi.check(ctx, mac) }.onSuccess {
                state = it
                error = ""
                if (it.status == "active" && baseline != null && sig(it) != baseline) { Prefs.saveAccount(ctx, it); onDone(it); return@LaunchedEffect }
            }.onFailure { error = "Bağlantı kurulamadı: " + it.message }
            delay(4000)
        }
    }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 26.dp, vertical = 22.dp)) {
        ActionButton("← Geri", { if (mode != 0) mode = 0 else onBack() })
        Spacer(Modifier.height(12.dp))
        Text("HESAP EKLE", fontSize = 26.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(12.dp))
        when (mode) {
            0 -> Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.widthIn(max = 700.dp)) {
                FocusCard({ mode = 2 }, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Manuel ekle", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Cyan)
                        Text("Panel türü (Xtream / M3U) seçip kullanıcı adı ve şifre ile hemen girin. Hesap cihaza kaydedilir.",
                            color = Gray2, fontSize = 14.sp)
                    }
                }
                FocusCard({ mode = 1 }, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("QR ile ekle (internet sitesinden)", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Cyan)
                        Text("Telefonla QR'ı okutup müşteri sitesinden giriş yapın; hesap bu TV'ye otomatik atanır.",
                            color = Gray2, fontSize = 14.sp)
                    }
                }
            }
            1 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(qr.asImageBitmap(), "Aktivasyon QR kodu", Modifier.size(220.dp))
                    Column(Modifier.widthIn(max = 460.dp)) {
                        Text("Telefonunuzla QR kodu okutun, açılan sayfada panel bilgilerinizi girin. Giriş yapılınca bu ekran kendiliğinden kapanır.",
                            color = Gray2, fontSize = 16.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("Cihaz MAC: " + mac, fontSize = 15.sp, color = Cyan)
                        Spacer(Modifier.height(10.dp))
                        Text("Durum: " + if (state.status == "active") "Bağlandı" else "Bekleniyor...", fontSize = 16.sp)
                        if (error.isNotBlank()) Text(error, color = Gray2, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        ActionButton("Bu hesap TV'de hazır → Ekle", {
                            if (state.status == "active") { Prefs.saveAccount(ctx, state); onDone(state) } else error = "Önce siteden giriş yapılmalı."
                        })
                    }
                }
            }
            2 -> ManualLogin(ctx, {}, { a -> onDone(a) })
        }
    }
}

@Composable
fun AccountsScreen(current: Activation, onSwitch: (Activation) -> Unit, onAddAccount: () -> Unit) {
    val ctx = LocalContext.current
    var accounts by remember { mutableStateOf(Prefs.accounts(ctx)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    var allP by remember { mutableStateOf(Prefs.allPanels(ctx)) }
    var edit by remember { mutableStateOf<Pair<Activation, Int>?>(null) }
    fun keyOf(a: Activation) = "${a.type}|${a.server}|${a.username}"
    val cur = keyOf(current)
    var mainK by remember { mutableStateOf(Prefs.mainPanel(ctx)) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 26.dp)) {
        Text("HESAPLARIM", fontSize = 24.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(10.dp))
        FocusCard(onAddAccount, Modifier.fillMaxWidth(), null, RoundedCornerShape(10.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("+ ", color = Cyan, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Column {
                    Text("Hesap ekle", color = Cyan, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("Manuel (panel seçip kullanıcı adı/şifre) veya QR ile internet sitesinden ekle.", color = Gray2, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Kayıtlı hesaplar arasında geçiş yapın. Yeni hesap eklemek için Ayarlar → Çıkış → M3U / Xtream sekmesinden giriş yapın.",
            color = Gray2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
        if (accounts.isEmpty()) Text("Kayıtlı hesap yok.", color = Gray2, fontSize = 18.sp)
        FocusCard({ val n = !allP; Prefs.setAllPanels(ctx, n); allP = n; Panels.reset(); LiveCache.all = emptyList(); LiveCache.cats = emptyList(); LiveCache.curKey = "" },
            Modifier.fillMaxWidth(), null, RoundedCornerShape(10.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (allP) "[X] " else "[ ] ", color = if (allP) Cyan else Gray2, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Column {
                    Text("Tüm panelleri birleştir", color = if (allP) Cyan else White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text("Tüm hesapların canlı kanalları, filmleri ve dizileri tek listede gelir (PanelAdı · Kategori). Kapatınca yalnızca seçili hesap görünür.",
                        color = Gray2, fontSize = 14.sp)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            accounts.forEachIndexed { i, a ->
                val isCur = keyOf(a) == cur
                val panelName = a.panel.ifBlank { a.server.removePrefix("http://").removePrefix("https://").substringBefore(":").ifBlank { "M3U" } }
                val title0 = a.name.ifBlank { a.username.ifBlank { panelName } }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    FocusCard({ if (!isCur) onSwitch(a) }, Modifier.weight(1f), if (i == 0) first else null, RoundedCornerShape(10.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text((if (isCur) "● " else "○ "), color = if (isCur) Cyan else Gray2, fontSize = 20.sp)
                            Column(Modifier.weight(1f)) {
                                Text(title0, color = if (isCur) Cyan else White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (a.panel.isNotBlank()) Text("Panel: ${a.panel}", color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1,
                                    modifier = Modifier.background(Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
                                Text("Kullanıcı: ${a.username.ifBlank { "-" }}  ·  Bitiş: ${formatExpiry(a.expires)}",
                                    color = Gray2, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (isCur) Text("Aktif", color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    val mk = Panels.accountKey(a)
                    val isMain = mk.isNotBlank() && mk == mainK
                    ActionButton(if (isMain) "★ Ana panel" else "Ana panel yap", {
                        if (isMain) { Prefs.setMainPanel(ctx, ""); mainK = "" }
                        else { Prefs.setMainPanel(ctx, mk); Prefs.setBootKey(ctx, mk); mainK = mk }
                    })
                    ActionButton("Düzenle", { edit = a to i })
                    if (!isCur) ActionButton("Sil", { Prefs.removeAccount(ctx, a); accounts = Prefs.accounts(ctx) })
                }
            }
        }
    }
    edit?.let { (a0, _) ->
        EditAccountDialog(a0, onSave = { na ->
            edit = null
            Prefs.removeAccount(ctx, a0); Prefs.saveAccount(ctx, na); accounts = Prefs.accounts(ctx); Panels.reset()
            if (keyOf(a0) == cur) onSwitch(na)
        }, onDismiss = { edit = null })
    }
}

/** Hesap düzenleme: isim, kullanıcı adı, şifre ve sunucu (panel) adresi. */
@Composable
private fun EditAccountDialog(a: Activation, onSave: (Activation) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(a.name) }
    var user by remember { mutableStateOf(a.username) }
    var pass by remember { mutableStateOf(a.password) }
    var srv by remember { mutableStateOf(a.server) }
    val isM3u = a.type != "xtream" && a.url.isNotBlank() && !a.url.contains("get.php")
    var m3u by remember { mutableStateOf(a.url) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = SheetBg, shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(18.dp).fillMaxWidth(.6f)) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hesabı düzenle", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Panel: " + a.panel.ifBlank { a.server }, color = Gray2, fontSize = 13.sp)
                BrandedTextField("Hesap adı", name, { name = it }, modifier = Modifier.fillMaxWidth(), requester = first)
                if (isM3u) {
                    BrandedTextField("M3U linki", m3u, { m3u = it }, modifier = Modifier.fillMaxWidth())
                } else {
                    BrandedTextField("Kullanıcı adı", user, { user = it }, modifier = Modifier.fillMaxWidth())
                    BrandedTextField("Şifre", pass, { pass = it }, modifier = Modifier.fillMaxWidth())
                    BrandedTextField("Sunucu (http://adres:port)", srv, { srv = it }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Kaydet", {
                        val na = if (isM3u) a.copy(name = name.trim(), url = m3u.trim(), username = user, password = pass)
                                 else a.copy(name = name.trim(), username = user.trim(), password = pass, server = srv.trim().trimEnd('/'))
                        onSave(na)
                    })
                    ActionButton("Vazgeç", onDismiss)
                }
                Text("Değişiklik kaydedilince hesap bu bilgilerle yeniden bağlanır.", color = Gray2, fontSize = 13.sp)
            }
        }
    }
}

/* ---------- film detay ---------- */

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
    val resume = remember(movie.id) { Prefs.resumePos(ctx, movie) }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = SheetBg, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.padding(18.dp).fillMaxWidth().fillMaxHeight(.92f)) {
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                // ÜST: poster + başlık/bilgiler (kısa, butonlara yer kalsın)
                Row {
                    AsyncImage(model = info["cover"]?.takeIf { it.isNotBlank() } ?: movie.icon, contentDescription = movie.name,
                        contentScale = ContentScale.Crop, modifier = Modifier.width(130.dp).aspectRatio(.68f).clip(RoundedCornerShape(10.dp)).background(UiTheme.panelSoft))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(movie.name, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text("● " + Panels.shortName(p), color = UiTheme.onAccent, fontSize = 15.sp, fontWeight = FontWeight.Black, maxLines = 1,
                            modifier = Modifier.background(Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                        val sub = listOf(info["releasedate"], info["genre"], info["duration"]).filter { !it.isNullOrBlank() }
                        if (sub.isNotEmpty()) Text(sub.joinToString(" | "), color = Cyan, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp))
                        if (!info["director"].isNullOrBlank()) Text("Yönetmen: " + info["director"], fontSize = 12.sp, color = Gray2,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        if (!info["actors"].isNullOrBlank()) Text("Oyuncular: " + info["actors"], fontSize = 12.sp, color = Gray2,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                // KONU: kalan alanı alır, kayar
                Text(info["plot"].orEmpty().ifBlank { "" }, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp))
                // BUTONLAR: her zaman görünür
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    val mm = "%d:%02d".format(resume / 60000, resume / 1000 % 60)
                    if (resume > 0) {
                        MiniBtn("▶ Devam et ($mm)", { onDismiss(); playItem(ctx, p, movie, startMs = resume) }, requester = first)
                        MiniBtn("↺ Baştan", { Prefs.clearResumePos(ctx, movie); onDismiss();
                            Prefs.setResumePos(ctx, movie, -1L); playItem(ctx, p, movie) })
                    } else {
                        MiniBtn("▶ Oynat", { onDismiss(); playItem(ctx, p, movie) }, requester = first)
                    }
                    MiniBtn(if (fav) "★ Favoride" else "☆ Favoriye ekle", {
                        Prefs.toggleFavItem(ctx, movie); favs = Prefs.favIds(ctx)
                    })
                    MiniBtn("Kapat", onDismiss)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    MiniBtn("Harici oynatıcı", { onDismiss(); playExternal(ctx, streamUrl(p, movie), movie.name) })
                    MiniBtn("İndir", { download(ctx, streamUrl(p, movie), movie.name) })
                }
            }
        }
    }
}

@Composable
private fun MiniBtn(text: String, onClick: () -> Unit, requester: FocusRequester? = null, modifier: Modifier = Modifier) {
    FocusCard(onClick, modifier, requester, RoundedCornerShape(8.dp)) {
        Text(text, maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/* ---------- dizi detay ---------- */

@Composable
fun SeriesDetail(ctx: Context, p: Playlist, series: StreamItem, onDismiss: () -> Unit) {
    var epMenu by remember { mutableStateOf<Pair<String, String>?>(null) }
    var epStart by remember { mutableStateOf<(() -> Unit)?>(null) }
    var seasons by remember { mutableStateOf<List<Season>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var season by remember { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    var fav by remember { mutableStateOf(Prefs.isFav(ctx, series)) }
    var info by remember { mutableStateOf(mapOf<String, String>()) }
    var showFull by remember { mutableStateOf(false) }
    var seasonOpen by remember { mutableStateOf(true) }
    val first = remember { FocusRequester() }
    // Son izlenenlerdeki "Dizi • 3. Sezon 2. Bölüm" kaydı açılırsa: asıl diziyi bul, o sezonu seç
    var sr by remember(series.id) { mutableStateOf(series) }
    var wantSeason by remember(series.id) { mutableIntStateOf(0) }
    LaunchedEffect(series.id) {
        if (series.categoryId == "ep" || series.name.contains(" • ")) {
            val base = series.name.substringBefore(" • ").trim()
            wantSeason = Regex("(\\d+)\\. Sezon").find(series.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val all = runCatching { Panels.rawItems(ctx, p, StreamKind.SERIES) }.getOrDefault(emptyList())
            val ok = Panels.ownerKey(series)
            all.firstOrNull { it.name.trim().equals(base, true) && (ok.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == ok }) }?.let { sr = it }
        }
    }
    LaunchedEffect(retry, sr.id) {
        loading = true; error = ""
        val psr = sr
        runCatching {
            coroutineScope {
                val m = async { if (p.type == SourceType.XTREAM) runCatching { XtreamClient(p).seriesMeta(sr.id) }.getOrDefault(emptyMap()) else emptyMap() }
                val s = async { Repo.seriesInfo(p, psr) }
                info = m.await(); s.await()
            }
        }.onSuccess {
            seasons = it; season = it.firstOrNull { s -> s.number == wantSeason }?.number ?: it.firstOrNull()?.number ?: 1
        }.onFailure { error = Panels.shortName(p) + " paneli: " + (it.message ?: "Bölümler yüklenemedi") }
        loading = false
        runCatching { first.requestFocus() }
    }
    val curEps = seasons.firstOrNull { it.number == season }?.episodes.orEmpty()
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(color = SheetBg, shape = RoundedCornerShape(0.dp), modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sr.name.substringBefore(" • ").trim(), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(12.dp))
                    Text("● " + Panels.shortName(p), color = UiTheme.onAccent, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1,
                        modifier = Modifier.background(Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    // SOL: poster + bilgi + özet (kaydırılabilir)
                    Column(Modifier.width(520.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        // afiş dikey (film kapağı) oranında: yüz/başlık kesilmeden görünür
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            AsyncImage(model = info["cover"]?.takeIf { it.isNotBlank() } ?: sr.icon, contentDescription = sr.name,
                                contentScale = ContentScale.Fit, modifier = Modifier.width(250.dp).aspectRatio(.68f).clip(RoundedCornerShape(10.dp)).background(UiTheme.panelSoft))
                        }
                        val sub = listOfNotNull(info["releasedate"], info["genre"], info["rating"]?.let { "★ $it" }).filter { it.isNotBlank() }
                        if (sub.isNotEmpty()) Text(sub.joinToString(" | "), color = Cyan, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        if (!info["director"].isNullOrBlank()) Text("Yönetmen: " + info["director"], fontSize = 12.sp, color = Gray2, modifier = Modifier.padding(top = 6.dp))
                        if (!info["actors"].isNullOrBlank()) Text("Oyuncular: " + info["actors"], fontSize = 12.sp, color = Gray2, modifier = Modifier.padding(top = 2.dp))
                        Text("ÖZET", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                        val plot = info["plot"].orEmpty()
                        Text(plot.ifBlank { if (!loading && info.isEmpty()) "Özet bilgisi bu dizide yok." else "" }, fontSize = 13.sp, lineHeight = 18.sp,
                            color = if (plot.isBlank()) Gray2 else White, maxLines = if (showFull) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        if (plot.length > 220) MiniBtn(if (showFull) "Özeti kısalt" else "Özetin tamamı", { showFull = !showFull }, requester = first,
                            modifier = Modifier.padding(top = 8.dp))
                        Spacer(Modifier.height(8.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    // SAĞ: sezon butonları + bölümler
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MiniBtn(if (fav) "★ Favoride" else "☆ Favoriye ekle", { Prefs.toggleFavItem(ctx, series); fav = !fav },
                                requester = if (info["plot"].isNullOrBlank() || info["plot"]!!.length <= 220) first else null)
                            Spacer(Modifier.width(8.dp))
                            MiniBtn("Kapat", onDismiss)
                            Spacer(Modifier.width(8.dp))
                            MiniBtn(if (seasonOpen) "Sezonları gizle" else "Sezonları göster", { seasonOpen = !seasonOpen })
                        }
                        if (seasonOpen && seasons.isNotEmpty()) {
                            Text("SEZONLAR (${seasons.size})", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                            LazyVerticalGrid(columns = GridCells.Adaptive(130.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp)) {
                                items(seasons, key = { it.number }) { s ->
                                    val on = season == s.number
                                    FocusCard({ season = s.number }, Modifier.fillMaxWidth(), null, RoundedCornerShape(8.dp)) {
                                        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                            Text(if (on) "● ${s.number}. Sezon" else "${s.number}. Sezon", fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                                maxLines = 1, color = if (on) Cyan else White)
                                            Text("${s.episodes.size} bölüm", fontSize = 11.sp, color = Gray2)
                                        }
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                            Text("$season. SEZON", color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text("${curEps.size} bölüm", color = Gray2, fontSize = 13.sp)
                        }
                        if (loading) Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) }
                        if (error.isNotBlank()) { Text(error, color = Accent); ActionButton("Tekrar Dene", { retry++ }) }
                        if (!loading && error.isBlank() && curEps.isEmpty()) Text("Bu sezonda bölüm bulunamadı. Panelde bu dizi için bölüm yok ya da bölümler başka bir sezonda. Yeniden denemek için Tekrar Dene tuşunu kullanın.",
                            color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
                        LazyVerticalGrid(columns = GridCells.Adaptive(200.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp)) {
                            items(curEps, key = { "${it.season}-${it.id}-${it.ep}" }) { ep ->
                                val epItem = StreamItem(ep.id, "${sr.name} • ${ep.season}. Sezon ${ep.ep}. Bölüm", ep.icon.ifBlank { sr.icon },
                                    categoryId = "ep", kind = StreamKind.MOVIE)
                                val epPos = Prefs.resumePos(ctx, epItem)
                                val epTitle = "${sr.name} • ${ep.season}. Sezon ${ep.ep}. Bölüm"
                                val epUrl = UrlBuilder.series(p, ep)
                                val startEp = {
                                    ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
    .putExtra("startMs", epPos)
    .putExtra("epKindId", epItem.id).putExtra("epName", epItem.name).putExtra("epIcon", epItem.icon)
    .putExtra("url", UrlBuilder.series(p, ep))
    .putExtra("urlA", UrlBuilder.seriesExt(p, ep, "m3u8")).putExtra("urlB", UrlBuilder.seriesExt(p, ep, "mp4")).putExtra("urlC", UrlBuilder.seriesExt(p, ep, "mkv"))
    .putExtra("title", "${sr.name} • ${ep.season}. Sezon ${ep.ep}. Bölüm")
    .putExtra("logo", ep.icon.ifBlank { sr.icon }).putExtra("live", false).putExtra("category", "Dizi bölümü")
    .putExtra("kind", StreamKind.SERIES.name).putExtra("streamItemId", ep.id)
                                    .putExtra("xtream", true).putExtra("epgServer", p.server).putExtra("epgUser", p.username).putExtra("epgPass", p.password))
                                }
                                val holdEp = Modifier.fillMaxWidth().onKeyEvent { e ->
                                    if (e.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN && e.nativeKeyEvent.repeatCount >= 2 &&
                                        e.nativeKeyEvent.keyCode in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER)) {
                                        epStart = startEp; epMenu = epUrl to epTitle; true
                                    } else false
                                }
                                FocusCard({ epStart = startEp; epMenu = epUrl to epTitle }, holdEp) { Column(Modifier.padding(12.dp)) {
                                    Text("${ep.season}. Sezon • ${ep.ep}. Bölüm", color = Cyan, fontSize = 13.sp)
                                    Text(ep.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 6.dp))
                                    if (epPos > 0) Text("▶ %d:%02d'den devam".format(epPos / 60000, epPos / 1000 % 60), color = Accent, fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 4.dp))
                                } }
                            }
                        }
                    }
                        epMenu?.let { (u, t) ->
                            val mFirst = remember { FocusRequester() }
                            LaunchedEffect(Unit) { delay(150); runCatching { mFirst.requestFocus() } }
                            Dialog(onDismissRequest = { epMenu = null }) {
                                Surface(color = SheetBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.widthIn(min = 320.dp, max = 560.dp)) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(t, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text("Nasıl açılsın?  (uygulama oynatıcısı / VLC vb.)", color = Gray2, fontSize = 14.sp)
                                        ActionButton("▶ Uygulamanın oynatıcısında izle", { epMenu = null; epStart?.invoke() }, Modifier.fillMaxWidth(), mFirst)
                                        ActionButton("Harici oynatıcı (VLC vb.)", { epMenu = null; playExternal(ctx, u, t) }, Modifier.fillMaxWidth())
                                        ActionButton("Kapat", { epMenu = null }, Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                }
            }
        }
    }
}


/* ---------- görüntülenim ---------- */

@Composable
fun HistoryScreen(p: Playlist) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(Prefs.history(ctx)) }
    var sel by remember { mutableStateOf<StreamItem?>(null) }
    val first = remember { FocusRequester() }
    var favs by remember { mutableStateOf(Prefs.favItems(ctx)) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val live = items.filter { it.kind == StreamKind.LIVE }
    val vods = items.filter { it.kind != StreamKind.LIVE }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("Görüntülenim", fontSize = 26.sp, fontWeight = FontWeight.Black) }
        if (items.isEmpty()) item { Text("Henüz izlenen bir yayın yok.", color = Gray2) }
        if (favs.isNotEmpty()) item {
            Column {
                Text("Favorilerim", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(favs, key = { _, it -> "f${it.kind}${it.id}" }) { i, it ->
                        FocusCard({
                            when (it.kind) {
                                StreamKind.LIVE -> playItem(ctx, Panels.resolve(it, p), it)
                                StreamKind.SERIES -> sel = it
                                else -> sel = it
                            }
                        }, Modifier.width(200.dp), if (i == 0) first else null) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(model = it.icon, contentDescription = it.name, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(UiTheme.panelSoft))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                                    Text(if (it.kind == StreamKind.LIVE) "Kanal" else if (it.kind == StreamKind.SERIES) "Dizi" else "Film",
                                        color = Cyan, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (live.isNotEmpty()) item {
            Column {
                Text("Son izlenen kanallar", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(live, key = { _, it -> "h${it.id}" }) { i, ch ->
                        FocusCard({ playItem(ctx, Panels.resolve(ch, p), ch) }, Modifier.width(200.dp), if (i == 0) first else null) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(model = ch.icon, contentDescription = ch.name, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(UiTheme.panelSoft))
                                Spacer(Modifier.width(10.dp))
                                Text(ch.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }
        if (vods.isNotEmpty()) item {
            Column {
                Text("İzlemeye devam et", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(vods, key = { _, it -> "v${it.kind}${it.id}" }) { _, it ->
                        Column(Modifier.width(150.dp)) {
                            PosterCard(it, { sel = it })
                            ActionButton("× Kaldır", { Prefs.removeHistory(ctx, "${it.kind.name}|${it.id}"); items = Prefs.history(ctx) }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
    sel?.let { s -> if (s.kind == StreamKind.SERIES) SeriesDetail(ctx, Panels.resolve(s, p), s) { sel = null; favs = Prefs.favItems(ctx) }
                   else MovieDetail(ctx, Panels.resolve(s, p), s) { sel = null; favs = Prefs.favItems(ctx) } }
}

/* ---------- ayarlar (şifresiz) ---------- */



@Composable
internal fun PanelChips(sel: String, onSel: (String) -> Unit) {
    val ctx = LocalContext.current
    var ver by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (Panels.map.size < 2) { runCatching { Panels.playlistsOf(ctx) }; ver++ } }
    val pls = Panels.map.values.toList()
    if (pls.size < 2 || ver < 0) return
    // ayarlarda seçili (aktif) hesabın paneli ★ ile işaretlenir
    val activeKey = Session.playlist?.let { Panels.key(it) } ?: ""
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
        ActionButton(if (sel.isBlank()) "● Tüm Paneller" else "Tüm Paneller", { onSel("") })
        pls.forEach { pl ->
            val k = Panels.key(pl)
            ActionButton((if (sel == k) "● " else "") + Panels.shortName(pl) + (if (k == activeKey) " ★" else ""), { onSel(k) })
        }
    }
}

/* ---------- güncelleme ---------- */

@Composable
fun UpdateDialog(info: Update.Info, onLater: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onLater) {
        Surface(color = SheetBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.widthIn(max = 620.dp)) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Yeni sürüm hazır: ${info.version}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cyan)
                Text("Kurulu sürüm: ${Update.currentVersion(ctx)}", color = Gray2, fontSize = 14.sp)
                Text(info.notes.lineSequence().filter { it.isNotBlank() && !it.trim().startsWith("#") }.take(6).joinToString("\n"),
                    color = White, fontSize = 14.sp, maxLines = 8)
                if (busy.isNotBlank()) Text(busy, color = Cyan)
                if (error.isNotBlank()) Text(error, color = Accent, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MiniBtn(if (busy.startsWith("İndiriliyor")) busy else "⬆ Şimdi Güncelle", {
                        if (busy.isNotBlank()) return@MiniBtn
                        scope.launch {
                            error = ""
                            try {
                                if (!Update.canInstall(ctx)) {
                                    Update.openInstallSettings(ctx)
                                    error = "Açılan ekranda bu uygulamaya izin verin, sonra tekrar Güncelle'ye basın."
                                    return@launch
                                }
                                busy = "İndiriliyor %0"
                                val f = Update.download(ctx, info.apkUrl) { p -> busy = "İndiriliyor %$p" }
                                busy = ""
                                Update.install(ctx, f)
                                onLater()
                            } catch (e: Exception) { busy = ""; error = "Güncelleme başarısız: " + (e.message ?: "") }
                        }
                    }, requester = first)
                    MiniBtn("Sonra", { Prefs.setUpdDismissed(ctx, info.version); onLater() })
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(activation: Activation, expires: String, onLogout: () -> Unit, branding: Branding, onAddAccount: () -> Unit = onLogout) {
    val ctx = LocalContext.current
    var showCats by remember { mutableStateOf(false) }
    var bgPlay by remember { mutableStateOf(Prefs.backgroundPlay(ctx)) }
    var prevSnd by remember { mutableStateOf(Prefs.previewSound(ctx)) }
    Row(Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.width(330.dp).verticalScroll(rememberScrollState())) {
            Text("Hesap", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            listOf("Üyelik adı" to activation.name, "Kullanıcı adı" to activation.username, "Bitiş tarihi" to formatExpiry(expires),
                "MAC adresi" to DeviceIdentity.mac(ctx), "Versiyon" to BuildConfig.VERSION_NAME,
                "Bağlantı türü" to if (activation.type == "xtream") "Xtream Codes" else "M3U",
                "Panel" to activation.panel).forEach { (k, v) ->
                Text(k, color = Gray2, fontSize = 13.sp)
                Text(v.ifBlank { "Belirtilmemiş" }, fontSize = 17.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            var devType by remember { mutableStateOf(Prefs.deviceType(ctx)) }
            ActionButton("Ekran tipi: " + when (devType) { "tv" -> "TV"; "phone" -> "Telefon"; "tablet" -> "Tablet"; else -> "Seçilmedi" }, {
                val n = when (devType) { "tv" -> "phone"; "phone" -> "tablet"; "tablet" -> "tv"; else -> "tv" }
                devType = n; Prefs.setDeviceType(ctx, n)
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            // ---- Tema ----
            Text("Tema", color = Gray2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UiTheme.themes.take(3).forEachIndexed { i, t ->
                    ActionButton((if (UiTheme.themeIdx == i) "● " else "") + t.name, { UiTheme.themeIdx = i; UiTheme.save(ctx) })
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (3 until UiTheme.themes.size).forEach { i -> val t = UiTheme.themes[i]
                    ActionButton((if (UiTheme.themeIdx == i) "● " else "") + t.name, { UiTheme.themeIdx = i; UiTheme.save(ctx) })
                }
            }
            Spacer(Modifier.height(8.dp))
            ActionButton("Şeffaflık: " + if (UiTheme.transparent) "AÇIK" else "KAPALI", { UiTheme.transparent = !UiTheme.transparent; UiTheme.save(ctx) })
            Text(if (UiTheme.transparent) "Butonlar ve kanal listesi yarı saydam; arkadaki yayın görünür." else "Butonlar ve kanal listesi dolu (opak).",
                color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            Spacer(Modifier.height(8.dp))
            Text("Renk", color = Gray2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UiTheme.accentList.forEachIndexed { i, (n, c) ->
                    FocusCard({ UiTheme.accentIdx = i; UiTheme.save(ctx) }, shape = RoundedCornerShape(8.dp)) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(18.dp).background(c, RoundedCornerShape(4.dp)))
                            Spacer(Modifier.width(6.dp))
                            Text((if (UiTheme.accentIdx == i) "● " else "") + n, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (UiTheme.accentIdx == i) Cyan else White)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            ActionButton("Önizleme sesi: " + if (prevSnd) "AÇIK" else "KAPALI", { prevSnd = !prevSnd; Prefs.setPreviewSound(ctx, prevSnd) }, Modifier.fillMaxWidth())
            Text(if (prevSnd) "Kanal listesindeki ön izleme sesli oynar." else "Ön izleme sessiz oynar.", color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
            ActionButton("Arka plan oynatma: " + if (bgPlay) "AÇIK" else "KAPALI", { bgPlay = !bgPlay; Prefs.setBackgroundPlay(ctx, bgPlay) }, Modifier.fillMaxWidth())
            Text(if (bgPlay) "Uygulamadan çıkıp geri girdiğinizde kanal kaldığı yerden oynamaya devam eder."
                else "Uygulamadan çıkınca yayın kapanır ve panel bağlantısı kesilir.", color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            var allP by remember { mutableStateOf(Prefs.allPanels(ctx)) }
            run {
                val mk0 = Prefs.mainPanel(LocalContext.current)
                val mn = Panels.activationFor(LocalContext.current, mk0)?.let { it.panel.ifBlank { it.name.ifBlank { it.username } } }
                    ?: Panels.map[mk0]?.let { Panels.shortName(it) }
                Text("Ana panel (açılışta bu gelir): " + (mn ?: "Hesaplarım'da seçin"), color = Gray2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
            }
            var showCrash by remember { mutableStateOf(false) }
            var crashTxt by remember { mutableStateOf("") }
            ActionButton("Hata kaydını göster (uygulama çöküyorsa)", {
                crashTxt = runCatching { java.io.File(ctx.filesDir, "crash.txt").takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
                if (crashTxt.isBlank()) crashTxt = "Hata kaydı yok (son açılışta çökmedi)."
                showCrash = true
            }, Modifier.fillMaxWidth())
            if (showCrash) Dialog(onDismissRequest = { showCrash = false }) {
                Surface(color = SheetBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(.8f)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Hata kaydı", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(crashTxt, fontSize = 12.sp, color = White, modifier = Modifier.padding(vertical = 8.dp).heightIn(max = 380.dp).verticalScroll(rememberScrollState()))
                        ActionButton("Kapat", { showCrash = false })
                    }
                }
            }
            ActionButton("Panelleri birleştir: " + if (allP) "AÇIK" else "KAPALI", {
                val n = !allP; allP = n; Prefs.setAllPanels(ctx, n); Panels.reset()
                LiveCache.all = emptyList(); LiveCache.cats = emptyList(); LiveCache.curKey = ""
            }, Modifier.fillMaxWidth())
            Text("AÇIK: tüm hesapların kanalları, filmleri, dizileri tek listede (PanelAdı · Kategori). KAPALI: yalnız seçili hesap.",
                color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            ActionButton("Kategorileri düzenle", { showCats = !showCats }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            ActionButton("＋ Hesap Ekle (Manuel / QR)", onAddAccount, Modifier.fillMaxWidth())
            Text("Yeni hesabı manuel (kullanıcı adı/şifre) veya QR ile internet sitesinden ekleyin; eklenen hesap Hesaplarım'da listelenir.",
                color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            var updMsg by remember { mutableStateOf("") }
            var upd by remember { mutableStateOf<Update.Info?>(null) }
            val updScope = rememberCoroutineScope()
            ActionButton(if (updMsg.isBlank()) "⟳ Güncelleme Kontrol Et" else updMsg, {
                updMsg = "Kontrol ediliyor..."
                updScope.launch {
                    val i = Update.check(ctx, skipToday = false)
                    updMsg = if (i == null) "En son sürümdesiniz (${Update.currentVersion(ctx)})" else ""
                    upd = i
                }
            }, Modifier.fillMaxWidth())
            upd?.let { UpdateDialog(it) { upd = null } }
            // ---- Altyazı arama ----
            var subKey by remember { mutableStateOf(Prefs.subApiKey(ctx)) }
            var subProv by remember { mutableStateOf(Prefs.subProvider(ctx)) }
            Text("Altyazı arama (internet)", color = Gray2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionButton((if (subProv == "subdl") "● " else "") + "SubDL", { subProv = "subdl"; Prefs.setSubProvider(ctx, subProv) })
                ActionButton((if (subProv == "os") "● " else "") + "OpenSubtitles", { subProv = "os"; Prefs.setSubProvider(ctx, subProv) })
            }
            BrandedTextField("API anahtarı", subKey, { subKey = it; Prefs.setSubApiKey(ctx, it) }, modifier = Modifier.fillMaxWidth(),
                placeholder = if (subProv == "os") "opensubtitles.com API anahtarı" else "subdl.com API anahtarı")
            Text(if (subKey.isBlank()) "Anahtar: subdl.com → giriş → API (ücretsiz). Girince altyazısız film/dizide Altyazı menüsünden Türkçe altyazı aranabilir."
                else "Altyazı araması hazır.", color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
            Spacer(Modifier.height(10.dp))
            // ---- Son izlenenleri temizle ----
            var clr by remember { mutableStateOf<Set<StreamKind>?>(null) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Son izlenen film/dizileri temizle", { clr = setOf(StreamKind.MOVIE, StreamKind.SERIES) })
                ActionButton("Son izlenen kanalları temizle", { clr = setOf(StreamKind.LIVE) })
            }
            Spacer(Modifier.height(10.dp))
            clr?.let { ks ->
                AlertDialog(onDismissRequest = { clr = null },
                    title = { Text(if (StreamKind.LIVE in ks) "Son izlenen kanallar" else "Son izlenen film / diziler") },
                    text = { Text("Bu listeyi tamamen silmek istiyor musun? (Favoriler silinmez)") },
                    confirmButton = { ActionButton("EVET, SİL", { Prefs.clearHistory(ctx, ks); clr = null }) },
                    dismissButton = { ActionButton("VAZGEÇ", { clr = null }) })
            }
            ActionButton("Hesaptan Çıkış Yap", onLogout, Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Text(branding.appName + " · ExoPlayer (Media3 1.4.1)\nHLS / HTTP / HTTPS yayın desteği", color = Gray2, fontSize = 13.sp)
        }
        if (showCats && BuildConfig.PHONE) {
            val dm = LocalContext.current.resources.displayMetrics
            androidx.compose.ui.window.Dialog(onDismissRequest = { showCats = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                Surface(color = SheetBg, modifier = Modifier.size((dm.widthPixels / dm.density).dp, (dm.heightPixels / dm.density).dp)) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        CategoryManage(ctx, onClose = { showCats = false })
                    }
                }
            }
        }
        if (showCats && !BuildConfig.PHONE) Box(Modifier.weight(1f).fillMaxHeight()) { CategoryManage(ctx) }
    }
}

@Composable
private fun CategoryManage(ctx: Context, onClose: (() -> Unit)? = null) {
    var kind by remember { mutableStateOf(StreamKind.LIVE) }
    var cats by remember { mutableStateOf<List<Category>>(emptyList()) }
    var hidden by remember { mutableStateOf(Prefs.hiddenCats(ctx)) }
    var editCat by remember { mutableStateOf<String?>(null) }
    var pinAsk by remember { mutableStateOf(false) }
    var pinNew by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val ph = BuildConfig.PHONE
    var q by remember { mutableStateOf("") }
    val shownCats = if (q.isBlank()) cats else cats.filter { it.name.contains(q, true) }
    LaunchedEffect(kind) {
        loading = true
        val p = Session.playlist ?: Prefs.playlists(ctx).firstOrNull()
        if (p != null) runCatching { Repo.categories(p, kind) }.onSuccess { cats = it }
        cats = cats.sortedBy { c -> Prefs.catOrder(ctx, kind.name).indexOf(c.id).let { if (it < 0) 9999 else it } }
        loading = false
    }
    editCat?.let { cid ->
        val c = cats.firstOrNull { catKey(kind, it) == cid }
        if (c != null) { ChannelEditor(ctx, kind, c.id, c.name) { editCat = null }; return@let }
    }
    var pinEdit by remember { mutableStateOf(false) }
    if (pinAsk) { PinGate(correct = { Prefs.pin(ctx) }, onOk = { pinAsk = false; pinEdit = true },
        onCancel = { pinAsk = false }, title = "Mevcut ebeveyn şifresini girin (varsayılan 1997)"); return }
    if (pinEdit) androidx.compose.ui.window.Dialog(onDismissRequest = { pinEdit = false }) {
        Surface(color = UiTheme.panel, shape = RoundedCornerShape(10.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Yeni ebeveyn şifresi", color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(pinNew, { pinNew = it.filter { ch -> ch.isDigit() }.take(8) }, placeholder = { Text("Yeni şifre (rakam)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(), colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("← Vazgeç", { pinEdit = false })
                    ActionButton("🔒 Kaydet", { if (pinNew.length >= 4) { Prefs.setPin(ctx, pinNew); pinNew = ""; pinEdit = false; android.widget.Toast.makeText(ctx, "Yeni şifre kaydedildi", android.widget.Toast.LENGTH_SHORT).show() } else android.widget.Toast.makeText(ctx, "En az 4 rakam", android.widget.Toast.LENGTH_SHORT).show() })
                }
            }
        }
    }
    onClose?.let { BackHandler { it() } }
    Column(Modifier.fillMaxSize()) {
        if (onClose != null) Row(verticalAlignment = Alignment.CenterVertically) {
            ActionButton("← Geri", onClose)
            Spacer(Modifier.width(10.dp))
            Text("Kategorileri gizle / sırala", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            Surface(shape = RoundedCornerShape(6.dp), color = Cyan.copy(alpha = .3f), modifier = Modifier.clickable { pinNew = ""; pinAsk = true }) {
                Text("🔒 Şifreyi değiştir", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
            }
        } else Text("Kategorileri gizle / sırala", fontSize = if (ph) 18.sp else 22.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            items(StreamKind.entries.toList()) { k ->
                val lbl = when (k) { StreamKind.LIVE -> "Canlı"; StreamKind.MOVIE -> "Film"; StreamKind.SERIES -> "Dizi" }
                ActionButton(if (k == kind) "● " + lbl else lbl, { kind = k; q = "" }) }
        }
        if (ph && onClose == null) Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(pinNew, { pinNew = it.filter { ch -> ch.isDigit() }.take(8) }, placeholder = { Text("Yeni şifre") }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.width(150.dp), colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
            Spacer(Modifier.width(8.dp))
            ActionButton(if (pinNew.isBlank()) "🔒 Kilidi değiştir (şifre yazın)" else "🔒 Kaydet", { if (pinNew.isBlank()) { pinNew = ""; pinAsk = true } else pinAsk = true })
        }
        if (ph && onClose == null) OutlinedTextField(q, { q = it }, placeholder = { Text("Kategori ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        if (onClose != null) OutlinedTextField(q, { q = it }, placeholder = { Text("Kategori ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).height(54.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        if (loading) CircularProgressIndicator(color = Cyan)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(shownCats, key = { _, it -> it.id }) { idx, c ->
                val i = cats.indexOfFirst { it.id == c.id }
                val k = catKey(kind, c)
                val isHidden = hidden.contains(k)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                    FocusCard({
                        hidden = if (isHidden) hidden - k else hidden + k
                        Prefs.setHiddenCats(ctx, hidden)
                    }, Modifier.weight(1f)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isHidden) "☐ " else "☑ ", color = if (isHidden) Gray2 else Cyan, fontSize = 18.sp)
                            Text(c.name, color = if (isHidden) Gray2 else White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    ActionButton("Kanallar", { editCat = catKey(kind, c) })
                    Spacer(Modifier.width(6.dp))
                    ActionButton("▲", {
                        if (i > 0) {
                            val l = cats.toMutableList(); l.add(i - 1, l.removeAt(i)); cats = l
                            Prefs.setCatOrder(ctx, kind.name, l.map { it.id })
                        }
                    })
                    Spacer(Modifier.width(6.dp))
                    ActionButton("▼", {
                        if (i >= 0 && i < cats.size - 1) {
                            val l = cats.toMutableList(); l.add(i + 1, l.removeAt(i)); cats = l
                            Prefs.setCatOrder(ctx, kind.name, l.map { it.id })
                        }
                    })
                }
            }
        }
    }
}

/** Ebeveyn kilidi PIN girişi. */
@Composable
fun PinGate(correct: () -> String, onOk: () -> Unit, onCancel: () -> Unit, title: String = "Bu kanal şifreli") {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    BackHandler { onCancel() }
    Surface(color = Color(0xFF0B0E12), modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("🔒", fontSize = 46.sp)
            Text(title, color = White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
            Text("Şifreyi girin", color = Gray2, fontSize = 14.sp)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(pin, { v -> pin = v.filter { it.isDigit() }.take(8); err = "" },
                singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                textStyle = androidx.compose.ui.text.TextStyle(color = White, fontSize = 24.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                modifier = Modifier.width(220.dp),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
            if (err.isNotBlank()) Text(err, color = Accent, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton("← Geri", onCancel)
                ActionButton("Giriş", { if (pin == correct()) onOk() else { err = "Yanlış şifre"; pin = "" } })
            }
        }
    }
}

/** Seçili kategorideki kanalları gizle / sil. */
@Composable
private fun ChannelEditor(ctx: Context, kind: StreamKind, catId: String, catName: String, onBack: () -> Unit) {
    var list by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var hidden by remember { mutableStateOf(Prefs.hiddenChans(ctx)) }
    var deleted by remember { mutableStateOf(Prefs.deletedChans(ctx)) }
    var q by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var moved by remember { mutableStateOf(Prefs.movedChans(ctx)) }
    var moveFor by remember { mutableStateOf<StreamItem?>(null) }
    var allCats by remember { mutableStateOf<List<Category>>(emptyList()) }
    LaunchedEffect(kind, catId) {
        loading = true
        val p = Session.playlist ?: Prefs.playlists(ctx).firstOrNull()
        if (p != null) runCatching {
            val all = if (Panels.map.size > 1) Panels.rawItems(ctx, p, kind)
                else (if (p.type == SourceType.M3U) Repo.m3uByKind(p, kind) else Repo.all(p, kind))
            list = Prefs.chanFilter(ctx, all).filter { it.categoryId == catId }
            allCats = Panels.categories(ctx, p, kind).sortedBy { c -> Prefs.catOrder(ctx, kind.name).indexOf(c.id).let { if (it < 0) 9999 else it } }
        }
        loading = false
    }
    moveFor?.let { ch ->
        val key = Prefs.chanKey(ch)
        androidx.compose.ui.window.Dialog(onDismissRequest = { moveFor = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(color = SheetBg, modifier = Modifier.fillMaxWidth(.92f).fillMaxHeight(.85f)) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ActionButton("← Geri", { moveFor = null }); Spacer(Modifier.width(10.dp))
                        Text("Taşı: " + ch.name, color = Cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.weight(1f))
                    }
                    Text("Kanalın aktarılacağı kategoriyi seçin", color = Gray2, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                    LazyColumn(Modifier.weight(1f)) {
                        items(allCats.size, key = { i -> "mv-${allCats[i].id}" }) { i ->
                            val c = allCats[i]
                            if (c.id == ch.categoryId) return@items
                            Surface(shape = RoundedCornerShape(6.dp), color = UiTheme.panelSoft, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable {
                                moved = moved + (key to c.id); Prefs.setMovedChans(ctx, moved); moveFor = null
                                list = list.filterNot { Prefs.chanKey(it) == key }
                                android.widget.Toast.makeText(ctx, "\"" + ch.name + "\" → " + c.name, android.widget.Toast.LENGTH_SHORT).show()
                            }) { Text(c.name, color = White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) }
                        }
                    }
                }
            }
        }
    }
    val shown = list.filter { q.isBlank() || it.name.contains(q, true) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionButton("← Geri", onBack)
            Spacer(Modifier.width(10.dp))
            Text(catName, color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("${shown.size}", color = Gray2, fontSize = 13.sp)
        }
        OutlinedTextField(q, { q = it }, placeholder = { Text("Kanal ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        Text("☑ Gizle  ·  Taşı: başka kategoriye aktar  ·  Sil: listeden kaldır", color = Gray2, fontSize = 12.sp)
        if (loading) CircularProgressIndicator(color = Cyan)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(shown, key = { _, it -> "ce-${it.id}-${it.name}" }) { _, ch ->
                val k = Prefs.chanKey(ch)
                val h = k in hidden; val d = k in deleted
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                    Surface(shape = RoundedCornerShape(6.dp), color = UiTheme.panelSoft, modifier = Modifier.weight(1f).clickable {
                        hidden = if (h) hidden - k else hidden + k; Prefs.setHiddenChans(ctx, hidden) }) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (h) "☐ " else "☑ ", color = if (h) Gray2 else Cyan, fontSize = 17.sp)
                            AsyncImage(model = ch.icon, contentDescription = null, contentScale = ContentScale.Fit,
                                modifier = Modifier.size(36.dp, 26.dp).clip(RoundedCornerShape(3.dp)).background(White).padding(2.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(ch.name, color = if (h || d) Gray2 else White, fontSize = 14.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, textDecoration = if (h || d) androidx.compose.ui.text.style.TextDecoration.LineThrough else null, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    if (BuildConfig.PHONE) Surface(shape = RoundedCornerShape(6.dp), color = Cyan.copy(alpha = .3f), modifier = Modifier.clickable { moveFor = ch }) {
                        Text("Taşı", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(shape = RoundedCornerShape(6.dp), color = if (d) Color(0xFF2E7D32) else Color(0xFF7A1F1F), modifier = Modifier.clickable {
                        deleted = if (d) deleted - k else deleted + k; Prefs.setDeletedChans(ctx, deleted)
                        hidden = if (d) hidden else hidden + k; Prefs.setHiddenChans(ctx, hidden) }) {
                        Text(if (d) "Geri al" else "Sil", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                }
            }
        }
    }
}
