package com.engplayer.app

import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import android.content.Intent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.Modifier
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** CROX TV telefon sürümü: parmakla kullanılan alt sekmeli arayüz (TV sürümünden bağımsız). */
@Composable
fun PhoneRoot(branding: Branding, activation: Activation, onSwitch: (Activation) -> Unit,
              onLogout: () -> Unit, onAddAccount: () -> Unit) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var startKind by remember { mutableStateOf(StreamKind.LIVE) }
    val p = remember(activation) { Session.playlist ?: Panels.playlistsOf(ctx).firstOrNull() }
    var upd by remember { mutableStateOf<Update.Info?>(null) }
    var addKey by remember { mutableIntStateOf(0) }
    // seçilen panel hesap olur: canlı, film ve dizi hep aynı panelden gelir
    val sw: (String) -> Unit = { k -> Panels.activationFor(ctx, k)?.let { a -> if (Session.playlist?.let { Panels.key(it) } != k) onSwitch(a) } }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(5000); runCatching { Update.check(ctx) }.getOrNull()?.let { upd = it } }
    if (addKey > 0) {
        Surface(Modifier.fillMaxSize(), color = SheetBg) {
            key(addKey) { AddAccountScreen({ addKey = 0 }) { a -> addKey = 0; if (a != activation) onSwitch(a) } }
        }
        return
    }
    val tabs = listOf("Canlı TV" to Icons.Filled.LiveTv, "Filmler" to Icons.Filled.Movie, "Diziler" to Icons.Filled.Tv,
        "Arama" to Icons.Filled.Search, "Hesabım" to Icons.Filled.Person)
    Scaffold(bottomBar = {
        NavigationBar(containerColor = Color(0xFF111418)) {
            tabs.forEachIndexed { i, (label, icon) ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i; if (i == 3) startKind = StreamKind.LIVE },
                    icon = { Icon(icon, label) }, label = { Text(label, fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.Black, selectedTextColor = Cyan,
                        indicatorColor = Cyan, unselectedIconColor = Gray2, unselectedTextColor = Gray2))
            }
        }
    }, containerColor = BgDark) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> PhoneList(ctx, p, StreamKind.LIVE, onPanel = sw)
                1 -> PhoneCatalog(ctx, p, StreamKind.MOVIE, onPanel = sw)
                2 -> PhoneCatalog(ctx, p, StreamKind.SERIES, onPanel = sw)
                3 -> PhoneSearch(ctx, p, startKind)
                else -> PhoneAccount(ctx, branding, activation, onSwitch, onLogout, { addKey++ })
            }
        }
    }
    upd?.let { UpdateDialog(it) { upd = null } }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = if (on) Cyan else PanelBg,
        modifier = Modifier.padding(end = 6.dp).clickable { onClick() }) {
        Text((if (on) "● " else "") + text, color = if (on) UiTheme.onAccent else White, fontSize = 13.sp,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
    }
}

@Composable
private fun PanelChipsPhone(sel: String, onSel: (String) -> Unit) {
    val pls = Panels.map.values.toList()
    if (pls.size < 2) return
    LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        item { Chip("Tüm Paneller", sel.isBlank()) { onSel("") } }
        items(pls.size) { i -> val pl = pls[i]; val k = Panels.key(pl); Chip(Panels.shortName(pl), sel == k) { onSel(k) } }
    }
}

private suspend fun loadKind(ctx: Context, p: Playlist?, kind: StreamKind): Pair<List<Category>, List<StreamItem>> =
    withContext(Dispatchers.IO) {
        if (p == null) return@withContext emptyList<Category>() to emptyList()
        runCatching { applyCatPrefs(ctx, kind, Panels.categories(ctx, p, kind)) to Panels.items(ctx, p, kind) }
            .getOrDefault(emptyList<Category>() to emptyList())
    }

private suspend fun loadKindErr(ctx: Context, p: Playlist, kind: StreamKind): Triple<List<Category>, List<StreamItem>, String> =
    withContext(Dispatchers.IO) {
        var e = ""
        runCatching { applyCatPrefs(ctx, kind, Panels.categories(ctx, p, kind)) to Panels.items(ctx, p, kind) }
            .fold({ Triple(it.first, it.second, "") }, { e = it.message ?: it.toString(); Triple(emptyList(), emptyList(), e) })
    }

/** Canlı TV: solda kategoriler (favorilerim / tüm kanallar / kategoriler), sağda kanal listesi. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneList(ctx: Context, p: Playlist?, kind: StreamKind, onPanel: (String) -> Unit = {}) {
    var q by remember { mutableStateOf("") }
    var selCat by remember { mutableStateOf("") }
    var pf by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(LiveCache.all.ifEmpty { DiskCache.loadItems(ctx, "PK2:items:LIVE").orEmpty() }) }
    var cats by remember { mutableStateOf(LiveCache.cats.ifEmpty { DiskCache.loadCats(ctx, "PK2:cats:LIVE").orEmpty() }) }
    var loading by remember { mutableStateOf(all.isEmpty()) }
    var retry by remember { mutableIntStateOf(0) }
    var err by remember { mutableStateOf("") }
    var favIds by remember { mutableStateOf(Prefs.favIds(ctx)) }
    val histLive = remember(all) { Prefs.history(ctx).filter { it.kind == StreamKind.LIVE }
        .map { h -> all.firstOrNull { it.name == h.name } ?: all.firstOrNull { it.id == h.id } ?: h }
        .distinctBy { it.name } }
    LaunchedEffect(retry) {
        loading = all.isEmpty()
        err = ""
        if (p != null && Prefs.allPanels(ctx)) {
            coroutineScope { Panels.loadLive(ctx, p) }; all = LiveCache.all; cats = applyCatPrefs(ctx, StreamKind.LIVE, LiveCache.cats); err = LiveCache.err
        } else if (p != null) {
            val (c, a, e) = loadKindErr(ctx, p, StreamKind.LIVE); cats = c; all = a; err = e
            LiveCache.cats = c; LiveCache.all = a
            LiveCache.curKey = LiveCache.keyOf(p.server, p.username)
        }
        if (all.isNotEmpty()) withContext(Dispatchers.IO) {
            DiskCache.saveItems(ctx, "PK2:items:LIVE", all); DiskCache.saveCats(ctx, "PK2:cats:LIVE", cats)
        }
        loading = false
    }
    val isFav = { it: StreamItem -> "${it.kind.name}-${it.id}" in favIds }
    val pfItems = remember(all, pf) { if (pf.isBlank()) all else all.filter { Panels.ownerKey(it).let { k -> k.isBlank() || k == pf } } }
    // seçilen panelde yalnız o panelin kategorileri (TV'deki gibi)
    val pfCats = remember(cats, pfItems, pf) {
        if (pf.isBlank()) cats else cats.filter { c -> Panels.ownerKeyCat(c.id).let { k -> k.isBlank() || k == pf } && pfItems.any { it.categoryId == c.id } }
    }
    val list = remember(all, q, selCat, pf, favIds, histLive) {
        if (selCat == RECENT_CAT) histLive.filter { q.isBlank() || it.name.contains(q, true) }
        else all.filter { (pf.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == pf }) &&
            (selCat.isBlank() || (if (selCat == FAV_CAT) isFav(it) else it.categoryId == selCat)) &&
            (q.isBlank() || it.name.contains(q, true)) }
    }
    var prevSel by remember { mutableStateOf<StreamItem?>(null) }
    LaunchedEffect(list) { if (list.none { it.id == prevSel?.id && it.name == prevSel?.name }) prevSel = list.firstOrNull() }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 640
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(160.dp).fillMaxHeight().padding(start = 8.dp, end = 4.dp)) {
            if (Prefs.allPanels(ctx)) PanelChipsPhone(pf) { k -> pf = k; selCat = "" }
            val favCount = remember(all, favIds) { all.count(isFav) }
            val entries = buildList<Triple<String, String, Int>> {
                add(Triple(FAV_CAT, "★ Favorilerim", favCount))
                add(Triple("", "Tüm Kanallar", pfItems.size))
                add(Triple(RECENT_CAT, "Son İzlenen", histLive.size))
                pfCats.forEach { c -> add(Triple(c.id, c.name, pfItems.count { it.categoryId == c.id })) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(entries.size, key = { i -> "k$i-${entries[i].first}" }) { i ->
                    val (id, name, n) = entries[i]
                    val on = selCat == id
                    Surface(color = if (on) Color(0xFF1E5A73) else Color(0xFF1A1F26), shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable { selCat = id; q = "" }) {
                        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (on) Box(Modifier.width(4.dp).height(18.dp).background(Cyan))
                            Text(name, color = if (on) Cyan else White, fontSize = 15.sp, maxLines = 1,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f).padding(start = if (on) 6.dp else 0.dp).basicMarquee(initialDelayMillis = 900, repeatDelayMillis = 2200))
                            Text(n.toString(), color = Gray2, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text((if (selCat == FAV_CAT) "FAVORİLERİM" else if (selCat == RECENT_CAT) "SON İZLENEN" else pfCats.firstOrNull { it.id == selCat }?.name ?: "TÜM KANALLAR").uppercase(),
                    color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${list.size} kanal", color = Gray2, fontSize = 12.sp)
            }
            OutlinedTextField(q, { q = it }, placeholder = { Text("Kanal ara…") }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
            if (loading) { CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp)) }
            if (!loading && all.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Kanallar yüklenemedi", color = Accent)
                    if (err.isNotBlank()) Text(err, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }
                TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(list.size, key = { i -> "l$i-${list[i].id}-${list[i].name}" }) { i ->
                    val ch = list[i]
                    val fav = isFav(ch)
                    Row(Modifier.fillMaxWidth().background(if (wide && prevSel?.id == ch.id && prevSel?.name == ch.name) Color(0xFF1E5A73) else Color.Transparent)
                            .combinedClickable(onClick = { if (prevSel?.id == ch.id && prevSel?.name == ch.name) playItem(ctx, p ?: return@combinedClickable, ch, list) else prevSel = ch },
                            onLongClick = {
                                Prefs.toggleFavItem(ctx, ch); favIds = Prefs.favIds(ctx)
                                android.widget.Toast.makeText(ctx, if (isFav(ch)) "★ Favorilere eklendi" else "Favoriden çıkarıldı",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            })
                        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("%03d".format(i + 1), color = Cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(46.dp))
                        Box(Modifier.size(52.dp, 38.dp).background(Color.White, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                            AsyncImage(model = ch.icon, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(3.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) { Text(if (ParentalLock.isLocked(ch)) "🔒 " + ch.name else ch.name, maxLines = 1, fontSize = 15.sp, modifier = if (wide) Modifier.basicMarquee(initialDelayMillis = 1200, repeatDelayMillis = 2500) else Modifier)
                            if (Prefs.allPanels(ctx)) Panels.ownerName(ch).takeIf { it.isNotBlank() }?.let {
                                Text(it, color = UiTheme.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1,
                                    modifier = Modifier.padding(top = 2.dp).background(Cyan, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) } }
                        TextButton({ Prefs.toggleFavItem(ctx, ch); favIds = Prefs.favIds(ctx) }) {
                            Text(if (fav) "★" else "☆", color = if (fav) Color(0xFFFFD54F) else Gray2, fontSize = 20.sp) }
                    }
                }
            }
        }
        if (wide) PhonePreview(p, prevSel, Modifier.weight(1.25f).fillMaxHeight().padding(end = 8.dp),
            onPlay = { val ch = prevSel; if (ch != null && p != null) playItem(ctx, p, ch, list) })
    }
}

/** Kanal önizleme + EPG (telefon, yatay ekran). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PhonePreview(p: Playlist?, item: StreamItem?, modifier: Modifier, onPlay: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycle = ctx as? androidx.lifecycle.LifecycleOwner
    val player = remember {
        ExoPlayer.Builder(ctx).build().apply {
            volume = if (Prefs.previewSound(ctx)) 1f else 0f
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener { override fun onPlayerError(e: androidx.media3.common.PlaybackException) {} })
        }
    }
    var retry by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    DisposableEffect(lifecycle) {
        val lc = lifecycle?.lifecycle
        val o = LifecycleEventObserver { _, ev -> when (ev) {
            Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> player.pause()
            Lifecycle.Event.ON_RESUME -> player.play(); else -> {} } }
        lc?.addObserver(o); onDispose { lc?.removeObserver(o) }
    }
    LaunchedEffect(item, p, retry) {
        player.stop(); player.clearMediaItems()
        val it = item ?: return@LaunchedEffect
        val pl = p ?: return@LaunchedEffect
        if (ParentalLock.isLocked(it)) return@LaunchedEffect
        runCatching {
            player.setMediaItem(MediaItem.fromUri(streamUrl(Panels.resolve(it, pl), it)))
            player.prepare(); player.play()
        }
    }
    var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
    var epgLoading by remember { mutableStateOf(false) }
    LaunchedEffect(item, p) {
        epg = emptyList()
        val ch = item ?: return@LaunchedEffect
        val fb = p ?: return@LaunchedEffect
        val pl = Panels.resolve(ch, fb)
        if (pl.type == SourceType.M3U) return@LaunchedEffect
        epgLoading = true
        epg = runCatching { Repo.epg(pl, ch) }.getOrDefault(emptyList())
        epgLoading = false
    }
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
            if (item != null) AndroidView(factory = { v -> PlayerView(v).apply { useController = false; setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS) } },
                update = { it.player = player }, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Kanal seçin", color = Gray2, fontSize = 14.sp) }
            if (item != null && ParentalLock.isLocked(item)) Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Text("🔒 Şifreli kanal", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            if (item != null) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = item.icon, contentDescription = null, modifier = Modifier.size(30.dp, 22.dp).clip(RoundedCornerShape(3.dp)).background(Color.White))
                Spacer(Modifier.width(8.dp))
                Text(item.name, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f).basicMarquee(initialDelayMillis = 1000, repeatDelayMillis = 2000))
                Surface(shape = RoundedCornerShape(16.dp), color = Cyan, modifier = Modifier.clickable { onPlay() }) {
                    Text("▶ Tam ekran", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("YAYIN AKIŞI", color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (epgLoading) CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(10.dp).size(22.dp))
        if (!epgLoading && epg.isEmpty()) Text(if (item == null) "" else "EPG bilgisi yok", color = Gray2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
            items(epg.size, key = { i -> "e$i-${epg[i].start}-${epg[i].title}" }) { i ->
                val e = epg[i]
                val now = epgEpoch(e.start)?.let { st -> System.currentTimeMillis() / 1000 in st..(epgEpoch(e.end) ?: st) } == true
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (now) Color(0xFF1E5A73) else Color(0xFF1A1F26)).padding(horizontal = 10.dp, vertical = 7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(epgTime(e.start) + " - " + epgTime(e.end), color = if (now) Cyan else Gray2, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        if (now) { Spacer(Modifier.width(6.dp)); Text("ŞİMDİ", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.background(Cyan, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) }
                    }
                    Text(e.title.ifBlank { "Program" }, color = White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

private fun epgEpoch(s: String): Long? = s.trim().toLongOrNull() ?: runCatching {
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply { isLenient = true }.parse(s.trim())?.time?.div(1000) }.getOrNull()

private fun epgTime(s: String): String {
    val t = epgEpoch(s) ?: return ""
    return java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t * 1000))
}

/** Film / dizi kataloğu: solda kategoriler, sağda arama + büyük afişler (TV düzeni). */
@Composable
private fun PhoneCatalog(ctx: Context, p: Playlist?, kind: StreamKind, onPanel: (String) -> Unit = {}) {
    var cats by remember { mutableStateOf<List<Category>>(emptyList()) }
    var items by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var sel by remember { mutableStateOf("") }
    var pf by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }
    var movie by remember { mutableStateOf<StreamItem?>(null) }
    var series by remember { mutableStateOf<StreamItem?>(null) }
    LaunchedEffect(kind, retry) {
        loading = true; error = ""
        val (c, a) = loadKind(ctx, p, kind); cats = c; items = a
        if (a.isEmpty()) error = "İçerik yüklenemedi"
        loading = false
    }
    val base = remember(items, pf) { if (pf.isBlank()) items else items.filter { Panels.ownerKey(it).let { k -> k.isBlank() || k == pf } } }
    val baseCats = remember(cats, pf) { if (pf.isBlank()) cats else cats.filter { (Panels.ownerKeyCat(it.id).let { k -> k.isBlank() || k == pf }) } }
    val favIds = Prefs.favIds(ctx)
    val hist = Prefs.history(ctx)
    val shown = remember(base, sel, hist, kind) {
        when (sel) {
            FAV_CAT -> Prefs.favItems(ctx).filter { f -> f.kind == kind && Panels.ownerKey(f).let { k -> pf.isBlank() || k.isBlank() || k == pf } }
                .map { f -> base.firstOrNull { it.id == f.id }?.let { it.copy(icon = it.icon.ifBlank { f.icon }) } ?: f }.distinctBy { it.id }
            RECENT_CAT -> hist.filter { it.kind == kind }.map { h -> base.firstOrNull { it.id == h.id } ?: h }
                .filter { pf.isBlank() || Panels.ownerKey(it).let { k -> k.isBlank() || k == pf } }.distinctBy { it.id }
            "" -> base
            else -> base.filter { it.categoryId == sel }
        }
    }
    // favoriler en üstte (★ Favoriler seçilmediyse)
    val favShown = remember(shown, favIds) { shown.filter { "${it.kind}-${it.id}" in favIds } }
    val ordered = remember(shown, favShown, sel) { if (sel == FAV_CAT) favShown else favShown + shown.filterNot { "${it.kind}-${it.id}" in favIds } }
    val filtered = remember(ordered, q) { if (q.isBlank()) ordered else ordered.filter { it.name.contains(q, true) } }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 600
    fun openItem(it: StreamItem) { if (kind == StreamKind.SERIES && p != null && p.type == SourceType.XTREAM) series = it else movie = it }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(if (wide) 230.dp else 172.dp).fillMaxHeight().padding(start = 8.dp, end = 6.dp)) {
            Text(if (kind == StreamKind.MOVIE) "FİLMLER" else "DİZİLER", fontSize = 19.sp, fontWeight = FontWeight.Black,
                color = Cyan, modifier = Modifier.padding(vertical = 8.dp))
            // telefon: panel seçimi yalnızca filtre (birleştir kapalıysa chip gösterilmez)
            if (Prefs.allPanels(ctx)) PanelChipsPhone(pf) { k -> pf = k; sel = "" }
            val entries = buildList<Triple<String, String, Int>> {
                add(Triple(FAV_CAT, "★ Favorilerim", base.count { "${it.kind}-${it.id}" in favIds }))
                add(Triple("", "Tümü", base.size))
                add(Triple(RECENT_CAT, "Son İzlenen", hist.count { it.kind == kind }))
                baseCats.forEach { c -> add(Triple(c.id, c.name, base.count { it.categoryId == c.id })) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(entries.size, key = { i -> "k$i-${entries[i].first}" }) { i ->
                    val (id, name, n) = entries[i]
                    val on = sel == id
                    val label = name.replace(Regex("(?i)^TR/(FILM|DIZI|SERIES|SERI)\\s*[►>»-]+\\s*"), "").trim().ifBlank { name }
                    Surface(color = if (on) Color(0xFF1E5A73) else Color(0xFF262C35), shape = RoundedCornerShape(5.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { sel = id; q = "" }) {
                        Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (on) Box(Modifier.width(5.dp).height(26.dp).background(Cyan))
                            Text(label, color = if (on) Cyan else White, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(start = if (on) 8.dp else 4.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(n.toString(), color = if (on) White else Gray2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp)) {
            Text((if (sel == FAV_CAT) "★ FAVORİLERİM" else if (sel == RECENT_CAT) "SON İZLENEN"
                else baseCats.firstOrNull { it.id == sel }?.name?.uppercase() ?: "TÜMÜ").uppercase(),
                color = Cyan, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).basicMarquee(initialDelayMillis = 1000, repeatDelayMillis = 2500))
            OutlinedTextField(q, { q = it }, placeholder = { Text(if (kind == StreamKind.MOVIE) "Film ara…" else "Dizi ara…") }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
            Text("${filtered.size} içerik", color = Gray2, fontSize = 12.sp)
            if (loading) CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp))
            if (!loading && error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, color = Accent, modifier = Modifier.weight(1f)); TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val posterH = ((maxHeight - 50.dp) / 2).coerceAtLeast(90.dp)
            LazyVerticalGrid(columns = GridCells.Fixed(if (wide) 6 else 3), Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered.size, key = { i -> "g$i-${filtered[i].id}-${filtered[i].name}" }) { i ->
                    val it = filtered[i]
                    Box {
                        Column(Modifier.fillMaxWidth().clickable { openItem(it) }) {
                            Box(Modifier.fillMaxWidth().height(posterH).clip(RoundedCornerShape(6.dp)).background(UiTheme.panelSoft)) {
                                AsyncImage(model = it.icon, contentDescription = it.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize())
                            }
                            Text(it.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = White, maxLines = 1,
                                modifier = Modifier.padding(top = 5.dp).basicMarquee(initialDelayMillis = 800, repeatDelayMillis = 1500))
                        }
                        Panels.ownerName(it).takeIf { n -> n.isNotBlank() }?.let { n ->
                            Text(n, color = UiTheme.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(Cyan, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp))
                        }
                        if (i < favShown.size && sel != FAV_CAT)
                            Text("★", color = UiTheme.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(5.dp).background(Cyan, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp))
                    }
                }
            }
            }
        }
    }
    movie?.let { m -> if (p != null) GpMovieInfo(ctx, Panels.resolve(m, p), m) { movie = null } }
    series?.let { s -> if (p != null) PhoneSeriesDetail(ctx, Panels.resolve(s, p), s) { series = null } }
}

/** Arama: canlı / film / dizi arasında sekme. */
@Composable
private fun PhoneSearch(ctx: Context, p: Playlist?, start: StreamKind) {
    var kind by remember { mutableStateOf(start) }
    var q by remember { mutableStateOf("") }
    var data by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var movie by remember { mutableStateOf<StreamItem?>(null) }
    var series by remember { mutableStateOf<StreamItem?>(null) }
    LaunchedEffect(kind) {
        loading = true
        data = if (kind == StreamKind.LIVE && LiveCache.all.isNotEmpty()) LiveCache.all else loadKind(ctx, p, kind).second
        loading = false
    }
    val res = remember(data, q) { if (q.isBlank()) emptyList() else data.filter { it.name.contains(q, true) }.take(200) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(q, { q = it }, placeholder = { Text("Ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        LazyRow(Modifier.padding(vertical = 6.dp)) {
            StreamKind.entries.forEach { k -> item { Chip(k.name, kind == k) { kind = k } } }
        }
        if (loading) CircularProgressIndicator(color = Cyan)
        Text(if (q.isBlank()) "Aramak için yazın" else "${res.size} sonuç", color = Gray2, fontSize = 12.sp)
        LazyColumn(Modifier.fillMaxSize()) {
            items(res.size, key = { i -> "s$i-${res[i].id}" }) { i ->
                val it = res[i]
                Row(Modifier.fillMaxWidth().clickable {
                    when {
                        it.kind == StreamKind.LIVE && p != null -> playItem(ctx, Panels.resolve(it, p), it, res)
                        it.kind == StreamKind.SERIES -> series = it
                        else -> movie = it
                    }
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(model = it.icon, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.size(46.dp).background(UiTheme.panelSoft, RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) { Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it.kind.name, color = Gray2, fontSize = 11.sp)
                            Panels.ownerName(it).takeIf { n -> n.isNotBlank() }?.let { n ->
                                Text(n, color = UiTheme.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(start = 6.dp).background(Cyan, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                        } }
                }
            }
        }
    }
    movie?.let { m -> if (p != null) GpMovieInfo(ctx, Panels.resolve(m, p), m) { movie = null } }
    series?.let { s -> if (p != null) PhoneSeriesDetail(ctx, Panels.resolve(s, p), s) { series = null } }
}

/** Hesabım: TV'deki gibi Hesaplarım (hesap ekle / sil) + Ayarlar. */
@Composable
private fun PhoneAccount(ctx: Context, branding: Branding, current: Activation, onSwitch: (Activation) -> Unit,
                         onLogout: () -> Unit, onAddAccount: () -> Unit) {
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 600
    if (!wide) {
        var showSet by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Chip("Hesaplarım", !showSet) { showSet = false }
                Chip("Ayarlar", showSet) { showSet = true }
            }
            if (showSet) Box(Modifier.weight(1f)) { SettingsScreen(current, current.expires, onLogout, branding, onAddAccount) }
            else Box(Modifier.weight(1f)) { AccountsScreen(current, onSwitch, onAddAccount) }
        }
    } else Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1.3f).fillMaxHeight()) { AccountsScreen(current, onSwitch, onAddAccount) }
        Box(Modifier.weight(1f).fillMaxHeight()) { SettingsScreen(current, current.expires, onLogout, branding, onAddAccount) }
    }
}

/** Telefon dizi detay: üstte afiş+özet (kaydırılır), yanında sezonlar ve bölümler. */
@Composable
private fun PhoneSeriesDetail(ctx: Context, p: Playlist, series: StreamItem, onDismiss: () -> Unit) {
    var seasons by remember { mutableStateOf<List<Season>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var season by remember { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    var fav by remember { mutableStateOf(Prefs.isFav(ctx, series)) }
    var info by remember { mutableStateOf(mapOf<String, String>()) }
    var showFull by remember { mutableStateOf(false) }
    LaunchedEffect(retry) {
        loading = true; error = ""
        runCatching {
            coroutineScope {
                val m = async { if (p.type == SourceType.XTREAM) runCatching { XtreamClient(p).seriesMeta(series.id) }.getOrDefault(emptyMap()) else emptyMap() }
                val s2 = async { Repo.seriesInfo(p, series) }
                info = m.await(); s2.await()
            }
        }.onSuccess { seasons = it; season = it.firstOrNull()?.number ?: 1 }.onFailure { error = it.message ?: "Bölümler yüklenemedi" }
        loading = false
    }
    val curEps = seasons.firstOrNull { it.number == season }?.episodes.orEmpty()
    // kaldığı yerden devam mı, baştan mı?
    var ask by remember { mutableStateOf<Triple<Long, String, Long>?>(null) }
    fun launchEp(ep: Episode, startMs: Long) {
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
            .putExtra("startMs", startMs)
            .putExtra("epKindId", ep.id).putExtra("epName", "${series.name} • ${ep.season}. Sezon ${ep.ep}. Bölüm")
            .putExtra("epIcon", ep.icon.ifBlank { series.icon })
            .putExtra("url", UrlBuilder.series(p, ep))
            .putExtra("urlA", UrlBuilder.seriesExt(p, ep, "m3u8")).putExtra("urlB", UrlBuilder.seriesExt(p, ep, "mp4")).putExtra("urlC", UrlBuilder.seriesExt(p, ep, "mkv"))
            .putExtra("title", "${series.name} • ${ep.season}. Sezon ${ep.ep}. Bölüm")
            .putExtra("logo", ep.icon.ifBlank { series.icon }).putExtra("live", false).putExtra("category", "Dizi bölümü")
            .putExtra("kind", StreamKind.SERIES.name).putExtra("streamItemId", ep.id)
            .putExtra("xtream", true).putExtra("epgServer", p.server).putExtra("epgUser", p.username).putExtra("epgPass", p.password))
    }
    ask?.let { (pos, nm, _) ->
        val cur = curEps.firstOrNull { "${it.season}-${it.ep}" == nm } ?: return@let
        AlertDialog(onDismissRequest = { ask = null },
            title = { Text("Kaldığınız yerden devam edilsin mi?") },
            text = { Text("%s  ·  kaldığınız yer: %d:%02d".format(nm, pos / 60000, pos / 1000 % 60)) },
            confirmButton = { TextButton({ ask = null; launchEp(cur, pos) }) { Text("Devam Et", color = Cyan, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ ask = null; launchEp(cur, 0L) }) { Text("Baştan Başlat") } })
    }
    BackHandler { onDismiss() }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(color = SheetBg, modifier = Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // SOL: afiş + bilgi + özet
                Column(Modifier.width(210.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(series.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    AsyncImage(model = info["cover"]?.takeIf { it.isNotBlank() } ?: series.icon, contentDescription = series.name,
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).aspectRatio(1.5f).clip(RoundedCornerShape(8.dp)).background(UiTheme.panelSoft))
                    Row(Modifier.padding(top = 8.dp)) {
                        TextButton({ Prefs.toggleFavItem(ctx, series); fav = !fav }) {
                            Text(if (fav) "★ Favoride" else "☆ Favoriye ekle", color = if (fav) Color(0xFFFFD54F) else Cyan) }
                        TextButton(onDismiss) { Text("← Geri", color = Cyan, fontWeight = FontWeight.Bold) }
                    }
                    val sub = listOfNotNull(info["releasedate"], info["genre"], info["rating"]?.let { "★ $it" }).filter { it.isNotBlank() }
                    if (sub.isNotEmpty()) Text(sub.joinToString(" | "), color = Cyan, fontSize = 12.sp)
                    if (!info["director"].isNullOrBlank()) Text("Yönetmen: " + info["director"], fontSize = 11.sp, color = Gray2, modifier = Modifier.padding(top = 4.dp))
                    if (!info["actors"].isNullOrBlank()) Text("Oyuncular: " + info["actors"], fontSize = 11.sp, color = Gray2)
                    Text("ÖZET", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    val plot = info["plot"].orEmpty()
                    Text(plot.ifBlank { if (!loading && info.isEmpty()) "Özet bilgisi bu dizide yok." else "" }, fontSize = 12.sp, lineHeight = 17.sp,
                        color = if (plot.isBlank()) Gray2 else White, maxLines = if (showFull) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis)
                    if (plot.length > 220) TextButton({ showFull = !showFull }) { Text(if (showFull) "Özeti kısalt" else "Özetin tamamı", color = Cyan, fontSize = 12.sp) }
                    Spacer(Modifier.height(12.dp))
                }
                // SAĞ: sezonlar + bölümler
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (loading) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = Cyan); Spacer(Modifier.width(8.dp)); Text("Bölümler yükleniyor…") }
                    if (error.isNotBlank()) { Text(error, color = Accent, fontSize = 13.sp); TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) } }
                    if (seasons.isNotEmpty()) {
                        Text("SEZONLAR (${seasons.size})", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        LazyRow(Modifier.padding(vertical = 6.dp)) {
                            items(seasons.size, key = { i -> "ss$i-${seasons[i].number}" }) { i ->
                                val s3 = seasons[i]; val on = season == s3.number
                                Chip("${s3.number}. Sezon · ${s3.episodes.size} bölüm", on) { season = s3.number }
                            }
                        }
                    }
                    Text("$season. SEZON  ·  ${curEps.size} bölüm", color = Gray2, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                    if (!loading && error.isBlank() && seasons.isNotEmpty() && curEps.isEmpty())
                        Text("Bu sezonda bölüm bulunamadı. Başka bir sezonu deneyin.", color = Gray2, fontSize = 13.sp)
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(curEps.size, key = { i -> "ep$i-${curEps[i].season}-${curEps[i].id}-${curEps[i].ep}" }) { i ->
                            val ep = curEps[i]
                            val epItem = StreamItem(ep.id, "${series.name} • ${ep.season}. Sezon ${ep.ep}. Bölüm", ep.icon.ifBlank { series.icon },
                                categoryId = "ep", kind = StreamKind.MOVIE)
                            val epPos = remember(ep.id) { Prefs.resumePos(ctx, epItem) }
                            Surface(color = UiTheme.panelSoft, shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable {
                                    if (epPos > 0) ask = Triple(epPos, "${ep.season}-${ep.ep}", ep.id) else launchEp(ep, 0L)
                                }) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(64.dp, 38.dp).clip(RoundedCornerShape(4.dp)).background(UiTheme.panelSoft)) {
                                        AsyncImage(model = ep.icon.ifBlank { series.icon }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("${ep.season}. Sezon • ${ep.ep}. Bölüm", color = Cyan, fontSize = 12.sp)
                                        Text(ep.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (epPos > 0) Text("▶ %d:%02d'den devam".format(epPos / 60000, epPos / 1000 % 60), color = Color(0xFFFFD54F), fontSize = 11.sp)
                                    }
                                    TextButton({ runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(UrlBuilder.series(p, ep)), "video/*")
                                            .putExtra("title", "${series.name} ${ep.ep}. Bölüm").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }.onFailure { android.widget.Toast.makeText(ctx, "Harici oynatıcı bulunamadı", android.widget.Toast.LENGTH_SHORT).show() } }) {
                                        Text("Harici", color = Color(0xFFB39DDB), fontSize = 12.sp) }
                                    Text("▶", color = Cyan, fontSize = 18.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
