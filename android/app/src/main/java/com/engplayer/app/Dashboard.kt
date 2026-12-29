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

private fun playItem(ctx: Context, p: Playlist, item: StreamItem) {
    val intent = Intent(ctx, PlayerActivity::class.java)
    intent.putExtra("url", item.url.ifBlank {
        if (item.kind == StreamKind.LIVE) UrlBuilder.live(p, item) else UrlBuilder.movie(p, item)
    })
    intent.putExtra("title", item.name).putExtra("logo", item.icon)
    intent.putExtra("category", item.categoryId)
    intent.putExtra("live", item.kind == StreamKind.LIVE)
    if (p.type == SourceType.XTREAM) {
        intent.putExtra("epgServer", p.server).putExtra("epgUser", p.username).putExtra("epgPass", p.password)
        if (item.kind == StreamKind.LIVE) intent.putExtra("streamId", item.id)
    }
    ctx.startActivity(intent)
}

enum class NavItem(val label: String) {
    LIVE("Canlı TV"), MOVIES("Filmler"), SERIES("Diziler"), SETTINGS("Ayarlar"), EXIT("Çıkış")
}

@Composable
fun DashboardScreen(branding: Branding, activation: Activation, onLogout: () -> Unit, onExit: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val playlist = Session.playlist ?: Prefs.playlists(ctx).firstOrNull()?.also { Session.playlist = it }
    var nav by remember { mutableStateOf(NavItem.LIVE) }
    var exit by remember { mutableStateOf(false) }
    var unpin by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    BackHandler {
        if (nav != NavItem.LIVE) nav = NavItem.LIVE else exit = true
    }
    if (activation.status == "suspended" || activation.status == "expired") {
        BrandBackground(branding) {
            Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center) {
                Logo(branding, 90.dp)
                Spacer(Modifier.height(24.dp))
                Text(branding.appName, fontSize = 36.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(20.dp))
                Text(if (activation.status == "expired") "Aboneliğinizin süresi doldu." else "Hesabınız askıya alındı.", color = Accent, fontSize = 28.sp)
                if (activation.message.isNotBlank()) Text(activation.message, fontSize = 20.sp, modifier = Modifier.padding(vertical = 18.dp))
                ActionButton("Çıkış Yap", onLogout, modifier = Modifier.padding(top = 12.dp))
            }
        }
        if (exit) ExitDialog({ exit = false }, { exit = false; onExit() })
        return
    }
    if (playlist == null) {
        BrandBackground(branding) { Column(Modifier.fillMaxSize().padding(40.dp)) {
            Text("Üyelik bilgileri bulunamadı.", fontSize = 28.sp)
            ActionButton("Çıkış Yap", onLogout)
        } }
        return
    }
    Row(Modifier.fillMaxSize().background(BgDark)) {
        Column(Modifier.width(260.dp).fillMaxHeight().background(Color(0xFF171B21)).padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(branding, 54.dp)
                Spacer(Modifier.width(12.dp))
                Text(branding.appName, fontWeight = FontWeight.Black, fontSize = 22.sp)
            }
            Spacer(Modifier.height(38.dp))
            NavItem.entries.forEachIndexed { i, item ->
                key(item) {
                    FocusCard({
                        if (item == NavItem.EXIT) exit = true
                        else if (item == NavItem.SETTINGS) { unpin++; nav = item }
                        else nav = item
                    }, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), requester = if (i == 0) first else null) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (nav == item) Box(Modifier.width(4.dp).height(28.dp).background(Cyan))
                            Spacer(Modifier.width(12.dp))
                            Icon(when(item) {
                                NavItem.LIVE -> Icons.Filled.LiveTv; NavItem.MOVIES -> Icons.Filled.Movie
                                NavItem.SERIES -> Icons.Filled.Tv; NavItem.SETTINGS -> Icons.Filled.Settings; NavItem.EXIT -> Icons.Filled.ExitToApp
                            }, null, tint = if (nav == item) Cyan else Color.LightGray)
                            Spacer(Modifier.width(12.dp))
                            Text(item.label, color = if (nav == item) Cyan else Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Bitiş tarihi", color = Color.Gray, fontSize = 13.sp)
            Text(formatExpiry(activation.expires), fontSize = 16.sp, modifier = Modifier.padding(vertical = 4.dp))
            Text(activation.name, color = Color.LightGray, fontSize = 14.sp)
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(30.dp)) {
            Header("Hoş geldiniz, ${activation.name.ifBlank { playlist.name }}", "${branding.appName} • TV izleme keyfi")
            when (nav) {
                NavItem.LIVE -> LiveScreen(playlist)
                NavItem.MOVIES -> CatalogScreen(playlist, StreamKind.MOVIE)
                NavItem.SERIES -> SeriesScreen(playlist)
                NavItem.SETTINGS -> key(unpin) { SettingsScreen(activation, onLogout, branding) }
                NavItem.EXIT -> Unit
            }
        }
    }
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
}

@Composable
fun LiveScreen(p: Playlist) {
    DashboardRows(p)
    Spacer(Modifier.height(30.dp))
    Text("Canlı Kanallar", fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    SplitCatalog(p, StreamKind.LIVE)
}

@Composable
fun CatalogScreen(p: Playlist, kind: StreamKind) {
    DashboardRows(p)
    Spacer(Modifier.height(30.dp))
    Text(if (kind == StreamKind.MOVIE) "Filmler" else "Diziler", fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    SplitCatalog(p, kind)
}

@Composable
private fun SplitCatalog(p: Playlist, kind: StreamKind) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var categories by remember { mutableStateOf<List<Category>>(emptyList()) }
    var items by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var selectedSeries by remember { mutableStateOf<StreamItem?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(p.id, kind, retry) {
        loading = true; error = ""
        runCatching {
            coroutineScope {
                val cats = async { Repo.categories(p, kind) }
                val all = async { kindItems(p, kind) }
                categories = cats.await(); items = all.await()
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
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered, key = { "live-${it.id}-${it.url}" }) { item ->
                    ChannelCard(p, item, filtered.indexOf(item) + 1)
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
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        PosterCard(item, {
                            if (kind == StreamKind.SERIES && p.type == SourceType.XTREAM) selectedSeries = item
                            else playItem(ctx, p, item)
                        })
                    }
                }
            }
        }
    }
    selectedSeries?.let { SeriesDetail(ctx, p, it) { selectedSeries = null } }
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
private fun ChannelCard(p: Playlist, item: StreamItem, number: Int) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    FocusCard({ playItem(ctx, p, item) }, Modifier.fillMaxWidth()) {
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
    var tab by remember { mutableIntStateOf(0) }
    var changePin by remember { mutableStateOf(false) }
    val tabs = listOf("Hesap", "Şifre Değiştir", "Oynatıcı", "Hakkında")
    Column {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            items(tabs) { title -> ActionButton(title, { tab = tabs.indexOf(title) }) }
        }
        Spacer(Modifier.height(24.dp))
        when (tab) {
            0 -> Column(Modifier.widthIn(max = 620.dp).verticalScroll(rememberScrollState())) {
                listOf("Üyelik adı" to activation.name, "Bitiş tarihi" to formatExpiry(activation.expires),
                    "MAC adresi" to DeviceIdentity.mac(ctx), "Versiyon" to BuildConfig.VERSION_NAME,
                    "Bağlantı türü" to if (activation.type == "xtream") "Xtream Codes" else "M3U",
                    "Panel" to activation.panel).forEach {
                    Text(it.first, color = Color.LightGray, fontSize = 16.sp)
                    Text(it.second.ifBlank { "Belirtilmemiş" }, fontSize = 23.sp, modifier = Modifier.padding(bottom = 18.dp))
                }
                ActionButton("Hesaptan Çıkış Yap", onLogout)
            }
            1 -> Column {
                Text("Ayar ekranı PIN'i", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Mevcut PIN'i değiştirerek uygulama ayarlarını koruyun.", color = Color.LightGray, modifier = Modifier.padding(vertical = 12.dp))
                ActionButton("PIN Değiştir", { changePin = true })
            }
            2 -> Column {
                Text("Oynatıcı", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("ExoPlayer / Media3 1.4.1", fontSize = 22.sp, modifier = Modifier.padding(vertical = 12.dp))
                Text("HLS ve HTTP/HTTPS yayın desteği\nOtomatik oynatma ve hata sonrası tekrar deneme\nCanlı yayın için düşük gecikmeli tampon", lineHeight = 30.sp)
            }
            3 -> Column {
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
    if (changePin && tab == 1) {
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
