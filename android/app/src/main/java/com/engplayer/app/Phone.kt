package com.engplayer.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** CROX TV telefon sürümü: parmakla kullanılan alt sekmeli arayüz (TV sürümünden bağımsız). */
@Composable
fun PhoneRoot(branding: Branding, activation: Activation, onSwitch: (Activation) -> Unit,
              onLogout: () -> Unit, onAddAccount: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var startKind by remember { mutableStateOf(StreamKind.LIVE) }
    val p = remember(activation) { Session.playlist ?: Panels.playlistsOf(ctx).firstOrNull() }
    var upd by remember { mutableStateOf<Update.Info?>(null) }
    var addKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(5000); runCatching { Update.check(ctx) }.getOrNull()?.let { upd = it } }
    if (addKey > 0) {
        Surface(Modifier.fillMaxSize(), color = BgDark) {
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
                        indicatorColor = Cyan, unselectedIconColor = Color.LightGray, unselectedTextColor = Color.LightGray))
            }
        }
    }, containerColor = BgDark) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> PhoneList(ctx, p, StreamKind.LIVE)
                1 -> PhoneCatalog(ctx, p, StreamKind.MOVIE)
                2 -> PhoneCatalog(ctx, p, StreamKind.SERIES)
                3 -> PhoneSearch(ctx, p, startKind)
                else -> PhoneAccount(ctx, activation, onSwitch, onLogout, { addKey++ })
            }
        }
    }
    upd?.let { UpdateDialog(it) { upd = null } }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = if (on) Cyan else Color(0xFF1E232B),
        modifier = Modifier.padding(end = 6.dp).clickable { onClick() }) {
        Text((if (on) "● " else "") + text, color = if (on) Color.Black else Color.White, fontSize = 13.sp,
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
        runCatching { Panels.categories(ctx, p, kind) to Panels.items(ctx, p, kind) }
            .getOrDefault(emptyList<Category>() to emptyList())
    }

/** Canlı TV: arama + kategori + panel şeridi, kaydırmalı kanal listesi. */
@Composable
private fun PhoneList(ctx: Context, p: Playlist?, kind: StreamKind) {
    var q by remember { mutableStateOf("") }
    var selCat by remember { mutableStateOf("") }
    var pf by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(LiveCache.all) }
    var cats by remember { mutableStateOf(LiveCache.cats) }
    var loading by remember { mutableStateOf(all.isEmpty()) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        if (all.isNotEmpty()) return@LaunchedEffect
        loading = true
        if (p != null && Prefs.allPanels(ctx)) {
            withContext(Dispatchers.IO) { Panels.loadLive(ctx, p) }; all = LiveCache.all; cats = LiveCache.cats
        } else {
            val (c, a) = loadKind(ctx, p, StreamKind.LIVE); cats = c; all = a
            // oynatıcı içindeki kanal listesi LiveCache'ten okur
            LiveCache.cats = c; LiveCache.all = a
            if (p != null) LiveCache.curKey = LiveCache.keyOf(p.server, p.username)
        }
        loading = false
    }
    val list = remember(all, q, selCat, pf) {
        all.filter { (pf.isBlank() || Panels.ownerKey(it) == pf) && (selCat.isBlank() || it.categoryId == selCat) &&
            (q.isBlank() || it.name.contains(q, true)) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(q, { q = it }, placeholder = { Text("Kanal ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        PanelChipsPhone(pf) { pf = it; selCat = "" }
        LazyRow(Modifier.padding(vertical = 6.dp)) {
            item { Chip("Tümü (${all.size})", selCat.isBlank()) { selCat = "" } }
            items(cats.size) { i -> val c = cats[i]; Chip(c.name, selCat == c.id) { selCat = c.id } }
        }
        Text("${list.size} kanal", color = Color.Gray, fontSize = 12.sp)
        if (loading) { CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp)) }
        if (!loading && all.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kanallar yüklenemedi", color = Accent, modifier = Modifier.weight(1f))
            TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(list.size, key = { i -> "l$i-${list[i].id}-${list[i].name}" }) { i ->
                val ch = list[i]
                Row(Modifier.fillMaxWidth().clickable { playItem(ctx, p ?: return@clickable, ch, list) }
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("%03d".format(i + 1), color = Cyan, fontSize = 13.sp, modifier = Modifier.width(42.dp))
                    AsyncImage(model = ch.icon, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.size(40.dp).background(Color(0xFF252B34), RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column { Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                        if (Prefs.allPanels(ctx)) Panels.ownerName(ch).takeIf { it.isNotBlank() }?.let { Text(it, color = Color.Gray, fontSize = 11.sp) } }
                }
            }
        }
    }
}

/** Film / dizi kataloğu: favoriler, kategoriler, panel şeridi ve afiş ızgarası. */
@Composable
private fun PhoneCatalog(ctx: Context, p: Playlist?, kind: StreamKind) {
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
    val favs = Prefs.favIds(ctx)
    val shown = remember(items, sel, pf, q) {
        items.filter { (pf.isBlank() || Panels.ownerKey(it) == pf) && (sel.isBlank() || it.categoryId == sel) &&
            (q.isBlank() || it.name.contains(q, true)) }
    }
    val favShown = remember(shown) { shown.filter { "${it.kind}-${it.id}" in favs } }
    val grid = remember(shown, favShown, sel) { if (sel == FAV_CAT) favShown else favShown + shown.filterNot { "${it.kind}-${it.id}" in favs } }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(q, { q = it }, placeholder = { Text(if (kind == StreamKind.MOVIE) "Film ara…" else "Dizi ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        PanelChipsPhone(pf) { pf = it; sel = "" }
        LazyRow(Modifier.padding(vertical = 6.dp)) {
            item { Chip("★ Favorilerim (${favShown.size})", sel == FAV_CAT) { sel = FAV_CAT } }
            item { Chip("Tümü", sel.isBlank()) { sel = "" } }
            items(cats.size) { i -> val c = cats[i]; Chip(c.name, sel == c.id) { sel = c.id } }
        }
        if (loading) { CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp)) }
        if (!loading && error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error, color = Accent, modifier = Modifier.weight(1f)); TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) }
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(grid.size, key = { i -> "g$i-${grid[i].id}" }) { i ->
                val it = grid[i]
                Column(Modifier.clickable { if (kind == StreamKind.SERIES && p != null && p.type == SourceType.XTREAM) series = it else movie = it }) {
                    Box {
                        AsyncImage(model = it.icon, contentDescription = it.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(.68f).background(Color(0xFF252B34), RoundedCornerShape(8.dp)))
                        if (i < favShown.size && sel != FAV_CAT) Text("★", color = Color(0xFFFFD54F), fontSize = 18.sp,
                            modifier = Modifier.padding(4.dp))
                    }
                    Text(it.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
    movie?.let { m -> if (p != null) MovieDetail(ctx, Panels.resolve(m, p), m) { movie = null } }
    series?.let { s -> if (p != null) SeriesDetail(ctx, Panels.resolve(s, p), s) { series = null } }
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
        Text(if (q.isBlank()) "Aramak için yazın" else "${res.size} sonuç", color = Color.Gray, fontSize = 12.sp)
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
                        modifier = Modifier.size(46.dp).background(Color(0xFF252B34), RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) { Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                        Text(it.kind.name, color = Color.Gray, fontSize = 11.sp) }
                }
            }
        }
    }
    movie?.let { m -> if (p != null) MovieDetail(ctx, Panels.resolve(m, p), m) { movie = null } }
    series?.let { s -> if (p != null) SeriesDetail(ctx, Panels.resolve(s, p), s) { series = null } }
}

/** Hesabım: hesaplar, hesap ekle, panel birleştirme, güncelleme, çıkış. */
@Composable
private fun PhoneAccount(ctx: Context, current: Activation, onSwitch: (Activation) -> Unit, onLogout: () -> Unit, onAddAccount: () -> Unit) {
    var accounts by remember { mutableStateOf(Prefs.accounts(ctx)) }
    var allP by remember { mutableStateOf(Prefs.allPanels(ctx)) }
    var updMsg by remember { mutableStateOf("") }
    var upd by remember { mutableStateOf<Update.Info?>(null) }
    val scope = rememberCoroutineScope()
    fun keyOf(a: Activation) = "${a.type}|${a.server}|${a.username}"
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("HESAPLARIM", fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp)) }
        items(accounts.size, key = { i -> "a$i-${keyOf(accounts[i])}" }) { i ->
            val a = accounts[i]; val cur = keyOf(a) == keyOf(current)
            Surface(shape = RoundedCornerShape(10.dp), color = if (cur) Color(0xFF172A33) else Color(0xFF1A1E24),
                modifier = Modifier.fillMaxWidth().clickable { if (!cur) onSwitch(a) }) {
                Column(Modifier.padding(14.dp)) {
                    Text((if (cur) "● " else "○ ") + a.name.ifBlank { a.username }, color = if (cur) Cyan else Color.White,
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("${a.username}  ·  Bitiş: ${formatExpiry(a.expires)}", color = Color.LightGray, fontSize = 12.sp)
                }
            }
        }
        item { Button(onClick = onAddAccount, Modifier.fillMaxWidth()) { Text("＋ Hesap Ekle (Manuel / QR)") } }
        item {
            Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFF1A1E24), modifier = Modifier.fillMaxWidth().clickable {
                val n = !allP; Prefs.setAllPanels(ctx, n); allP = n; Panels.reset()
                LiveCache.all = emptyList(); LiveCache.cats = emptyList(); LiveCache.curKey = ""
            }) { Column(Modifier.padding(14.dp)) {
                Text((if (allP) "☑ " else "☐ ") + "Tüm panelleri birleştir", color = if (allP) Cyan else Color.White, fontWeight = FontWeight.SemiBold)
                Text("Tüm hesapların kanalları, filmleri ve dizileri tek listede.", color = Color.LightGray, fontSize = 12.sp) } }
        }
        item { OutlinedButton(onClick = {
            updMsg = "Kontrol ediliyor…"
            scope.launch {
                val i = Update.check(ctx, skipToday = false)
                updMsg = if (i == null) "En son sürümdesiniz (${Update.currentVersion(ctx)})" else ""; upd = i
            }
        }, Modifier.fillMaxWidth()) { Text(updMsg.ifBlank { "Güncelleme Kontrol Et (${Update.currentVersion(ctx)})" }) } }
        item { TextButton(onClick = onLogout, Modifier.fillMaxWidth()) { Text("Hesaptan Çıkış Yap", color = Accent) } }
        item { Spacer(Modifier.height(24.dp)) }
    }
    upd?.let { UpdateDialog(it) { upd = null } }
}
