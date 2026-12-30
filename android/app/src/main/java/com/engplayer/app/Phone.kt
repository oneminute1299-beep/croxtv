package com.engplayer.app

import android.content.Context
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

/** Canlı TV: solda kategoriler (favorilerim / tüm kanallar / kategoriler), sağda kanal listesi. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneList(ctx: Context, p: Playlist?, kind: StreamKind) {
    var q by remember { mutableStateOf("") }
    var selCat by remember { mutableStateOf("") }
    var pf by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(LiveCache.all) }
    var cats by remember { mutableStateOf(LiveCache.cats) }
    var loading by remember { mutableStateOf(all.isEmpty()) }
    var retry by remember { mutableIntStateOf(0) }
    var favIds by remember { mutableStateOf(Prefs.favIds(ctx)) }
    LaunchedEffect(retry) {
        if (all.isNotEmpty()) return@LaunchedEffect
        loading = true
        if (p != null && Prefs.allPanels(ctx)) {
            withContext(Dispatchers.IO) { Panels.loadLive(ctx, p) }; all = LiveCache.all; cats = LiveCache.cats
        } else {
            val (c, a) = loadKind(ctx, p, StreamKind.LIVE); cats = c; all = a
            LiveCache.cats = c; LiveCache.all = a
            if (p != null) LiveCache.curKey = LiveCache.keyOf(p.server, p.username)
        }
        loading = false
    }
    val isFav = { it: StreamItem -> "${it.kind.name}-${it.id}" in favIds }
    val list = remember(all, q, selCat, pf, favIds) {
        all.filter { (pf.isBlank() || Panels.ownerKey(it) == pf) &&
            (selCat.isBlank() || (if (selCat == FAV_CAT) isFav(it) else it.categoryId == selCat)) &&
            (q.isBlank() || it.name.contains(q, true)) }
    }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(140.dp).fillMaxHeight().padding(start = 8.dp, end = 4.dp)) {
            PanelChipsPhone(pf) { pf = it; selCat = "" }
            val favCount = remember(all, favIds) { all.count(isFav) }
            val entries = buildList<Triple<String, String, Int>> {
                add(Triple(FAV_CAT, "★ Favorilerim", favCount))
                add(Triple("", "Tüm Kanallar", all.size))
                cats.forEach { c -> add(Triple(c.id, c.name, all.count { it.categoryId == c.id })) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(entries.size, key = { i -> "k$i-${entries[i].first}" }) { i ->
                    val (id, name, n) = entries[i]
                    val on = selCat == id
                    Surface(color = if (on) Color(0xFF1E5A73) else Color(0xFF1A1F26), shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable { selCat = id; q = "" }) {
                        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (on) Box(Modifier.width(4.dp).height(18.dp).background(Cyan))
                            Text(name, color = if (on) Cyan else Color.White, fontSize = 13.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f).padding(start = if (on) 6.dp else 0.dp))
                            Text(n.toString(), color = Color.Gray, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text((if (selCat == FAV_CAT) "FAVORİLERİM" else cats.firstOrNull { it.id == selCat }?.name ?: "TÜM KANALLAR").uppercase(),
                    color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${list.size} kanal", color = Color.Gray, fontSize = 12.sp)
            }
            OutlinedTextField(q, { q = it }, placeholder = { Text("Kanal ara…") }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
            if (loading) { CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp)) }
            if (!loading && all.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kanallar yüklenemedi", color = Accent, modifier = Modifier.weight(1f))
                TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(list.size, key = { i -> "l$i-${list[i].id}-${list[i].name}" }) { i ->
                    val ch = list[i]
                    val fav = isFav(ch)
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { playItem(ctx, p ?: return@combinedClickable, ch, list) },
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
                        Column(Modifier.weight(1f)) { Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                            if (Prefs.allPanels(ctx)) Panels.ownerName(ch).takeIf { it.isNotBlank() }?.let { Text(it, color = Color.Gray, fontSize = 11.sp) } }
                        TextButton({ Prefs.toggleFavItem(ctx, ch); favIds = Prefs.favIds(ctx) }) {
                            Text(if (fav) "★" else "☆", color = if (fav) Color(0xFFFFD54F) else Color.Gray, fontSize = 20.sp) }
                    }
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
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }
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
    val base = remember(items, pf) { if (pf.isBlank()) items else items.filter { Panels.ownerKey(it) == pf } }
    val baseCats = remember(cats, pf) { if (pf.isBlank()) cats else cats.filter { it.id.startsWith("PK|$pf|") || !it.id.startsWith("PK|") } }
    Column(Modifier.fillMaxSize()) {
        if (loading) CircularProgressIndicator(color = Cyan, modifier = Modifier.padding(16.dp))
        if (!loading && error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            Text(error, color = Accent, modifier = Modifier.weight(1f)); TextButton({ retry++ }) { Text("Tekrar Dene", color = Cyan) }
        }
        PanelChipsPhone(pf) { pf = it; open = null }
        OutlinedTextField(q, { q = it }, placeholder = { Text(if (kind == StreamKind.MOVIE) "Film ara…" else "Dizi ara…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
        val op = open
        val allHits = remember(base, q) { if (q.isBlank()) emptyList() else base.filter { it.name.contains(q, true) }.take(300) }
        if (op == null && q.isNotBlank()) {
            Text("${allHits.size} sonuç", color = Color.LightGray, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
            LazyVerticalGrid(columns = GridCells.Adaptive(104.dp), Modifier.fillMaxSize().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(allHits.size, key = { i -> "q$i-${allHits[i].id}" }) { i ->
                    val it = allHits[i]
                    Column(Modifier.clickable { if (kind == StreamKind.SERIES && p != null && p.type == SourceType.XTREAM) series = it else movie = it }) {
                        AsyncImage(model = it.icon, contentDescription = it.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(.68f).background(Color(0xFF252B34), RoundedCornerShape(8.dp)))
                        Text(it.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            return@Column
        }
        if (op == null) {
            val favIds0 = Prefs.favIds(ctx)
            val hist0 = Prefs.history(ctx)
            val recent = remember(hist0, kind) { hist0.count { it.kind == kind } }
            val favN = remember(base, favIds0) { base.count { "${it.kind}-${it.id}" in favIds0 } }
            val entries = buildList<Triple<String, String, Int>> {
                add(Triple("", "Tümü", base.size))
                add(Triple(FAV_CAT, "★ Favorilerim", favN))
                add(Triple(RECENT_CAT, "Son İzlenen", recent))
                baseCats.forEach { c -> add(Triple(c.id, c.name, base.count { it.categoryId == c.id })) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(entries.size, key = { i -> "k$i-${entries[i].first}" }) { i ->
                    val (id, name, n) = entries[i]
                    Surface(color = Color(0xFF1A1F26), shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clickable { open = id to name }) {
                        Row(Modifier.heightIn(min = 46.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = if (id == FAV_CAT) Cyan else Color.White, fontSize = 14.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontWeight = if (id == FAV_CAT) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f))
                            Text(n.toString(), color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        else {
            val favIds = Prefs.favIds(ctx)
            val hist = Prefs.history(ctx)
            val shown = remember(op, base, kind) {
                when (op.first) {
                    FAV_CAT -> base.filter { "${it.kind}-${it.id}" in favIds }
                    RECENT_CAT -> hist.filter { it.kind == kind }.mapNotNull { h -> base.firstOrNull { it.id == h.id } }.distinctBy { it.id }
                    "" -> base
                    else -> base.filter { it.categoryId == op.first }
                }
            }
            val filtered = remember(shown, q) { if (q.isBlank()) shown else shown.filter { it.name.contains(q, true) } }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ open = null }) { Text("‹ Geri", color = Cyan, fontSize = 16.sp) }
                Text(op.second.uppercase(), color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("${filtered.size}", color = Color.LightGray, fontSize = 13.sp)
            }
            OutlinedTextField(q, { q = it }, placeholder = { Text("Bu kategoride ara…") }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan))
            LazyVerticalGrid(columns = GridCells.Adaptive(104.dp), Modifier.fillMaxSize().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered.size, key = { i -> "g$i-${filtered[i].id}" }) { i ->
                    val it = filtered[i]
                    Column(Modifier.clickable { if (kind == StreamKind.SERIES && p != null && p.type == SourceType.XTREAM) series = it else movie = it }) {
                        AsyncImage(model = it.icon, contentDescription = it.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(.68f).background(Color(0xFF252B34), RoundedCornerShape(8.dp)))
                        Text(it.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
    }
    movie?.let { m -> if (p != null) GpMovieInfo(ctx, Panels.resolve(m, p), m) { movie = null } }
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
    movie?.let { m -> if (p != null) GpMovieInfo(ctx, Panels.resolve(m, p), m) { movie = null } }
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
