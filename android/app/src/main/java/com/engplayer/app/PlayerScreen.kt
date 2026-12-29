package com.engplayer.app

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** Oynatıcıdaki kumanda tuşları için durum (MainActivity/PlayerActivity tarafından yönetilir). */
class PlayerUi {
    var showControls by mutableStateOf(true)
    /** OK ile açılan kategoriler + kanallar katmanı. CH+/- bilgi çubuğunu gösterir ama katmanı açmaz. */
    var overlay by mutableStateOf(false)
    var overlayFor by mutableStateOf(-1L)
    /** Kanal değişince yalnız bilgi çubuğu görünür (alt butonlar gizli). */
    var infoOnly by mutableStateOf(false)
    /** Ekran boşken ► ile açılan sağ hızlı panel: favoriler + son 10 kanal. */
    var quickPanel by mutableStateOf(false)
    /** Kontroller kapalıyken yapılan sarımda kısa gösterge (ms sapma); id her sarımda artar. */
    var seekToast by mutableStateOf(0L)
    var seekToastId by mutableIntStateOf(0)
    /** Kanal listesinde odaklı kanal ve açık seçenek menüsü (harici oynatıcı, favori …). */
    var overlayFocus by mutableStateOf<StreamItem?>(null)
    var channelMenuFor by mutableStateOf<StreamItem?>(null)
    var curIndex by mutableStateOf(-1)
    var channels: List<StreamItem> = emptyList()
    /** Bu oturumda izlenen kanallar (en yeni başta) — "Son 10 Kanal" paneli için. */
    val recent: MutableList<StreamItem> = java.util.Collections.synchronizedList(mutableListOf())
    var player: ExoPlayer? = null
    fun seek(ms: Long) { player?.let { it.seekTo((it.currentPosition + ms).coerceAtLeast(0)) } }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
fun PlayerScreen(
    ui: PlayerUi, url: String, title: String, category: String, logo: String, live: Boolean,
    epg: String, clock: String, onPickChannel: (Int) -> Unit, onPickItem: (StreamItem) -> Unit, onExternal: (StreamItem) -> Unit,
    subtitleUrls: List<Pair<String, String>>
) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf("") }
    var retryKey by remember { mutableIntStateOf(0) }
    var retryCount by remember { mutableIntStateOf(0) }
    val latestRetry = rememberUpdatedState(retryCount)
    val player = remember {
        val loadControl = if (live) DefaultLoadControl.Builder()
            .setBufferDurationsMs(2000, 15000, 1000, 2000).build() else DefaultLoadControl()
        ExoPlayer.Builder(ctx).setLoadControl(loadControl).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = if (live) "Yayın yeniden bağlanıyor..." else "Yayın oynatılamadı: ${e.message}"
                    if (live || latestRetry.value < 3) { retryCount++; retryKey++ }
                    else error = "Yayın oynatılamadı. Bağlantınızı veya yayın adresini kontrol edin."
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) error = ""
                }
            })
        }
    }
    DisposableEffect(player) { ui.player = player; onDispose { ui.player = null; player.release() } }
    // -1 = kapalı, -2 = gömülü, >=0 = harici altyazı
    var subSel by remember { mutableIntStateOf(-1) }
    val subFiles = remember(subtitleUrls) { subtitleUrls.mapIndexed { i, (_, u) -> u to downloadSub(ctx, u, i) }.filter { it.second != null } }
    LaunchedEffect(url, retryKey, subSel) {
        if (url.isBlank()) { error = "Geçersiz yayın adresi"; return@LaunchedEffect }
        if (retryKey > 0) delay(1500)
        if (retryKey == 0) retryCount = 0
        val resumeAt = player.currentPosition
        val b = MediaItem.Builder().setUri(url).setMimeType(
            if (url.contains(".m3u8", true) || url.contains("type=m3u", true)) MimeTypes.APPLICATION_M3U8 else null)
        if (subSel >= 0) subFiles.getOrNull(subSel)?.second?.let { f ->
            b.setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(f))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("tr").setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT).build()))
        }
        player.setMediaItem(b.build())
        player.prepare()
        player.playWhenReady = true
        if (resumeAt > 0) player.seekTo(resumeAt)
    }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var playing by remember { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) { while (true) { tracks = player.currentTracks; playing = player.isPlaying; delay(800) } }
    LaunchedEffect(tracks, subSel) {
        val p = player.trackSelectionParameters.buildUpon()
        if (subSel == -2) {
            val g = tracks?.groups.orEmpty().firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
            if (g != null) p.setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false)
                .addOverride(TrackSelectionOverride(g.mediaTrackGroup, 0))
        } else if (subSel == -1) {
            p.setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true)
        }
        player.trackSelectionParameters = p.build()
    }
    // ekran modu: 0 uyarla, 1 doldur, 2 geril, 3 kırp
    var resize by remember { mutableIntStateOf(0) }
    var showSubMenu by remember { mutableStateOf(false) }
    var subSize by remember { mutableIntStateOf(1) }
    var showTrackMenu by remember { mutableStateOf(false) }
    BackHandler {
        if (ui.quickPanel) { ui.quickPanel = false }
        else if (ui.overlay) { ui.overlay = false; ui.showControls = true }
        else if (ui.showControls) { ui.showControls = false }
        else (ctx as? PlayerActivity)?.let { (it as PlayerActivity).exitByUser() }
    }

    // kumanda otomatik gizleme

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { pos = player.currentPosition; dur = player.duration.coerceAtLeast(0); delay(500) } }
    val seekReq = remember { FocusRequester() }
    val playReq = remember { FocusRequester() }
    var focusedKey by remember { mutableStateOf(0) }
    // kontroller açılınca odak ilerleme çubuğunda (film/dizi): ◄► ile sar, ▼ ile butonlara in
    LaunchedEffect(ui.showControls) { if (ui.showControls && !ui.infoOnly && !ui.overlay) { delay(80); runCatching { if (!live && dur > 0) seekReq.requestFocus() else playReq.requestFocus() } } }
    // 5 sn hareketsizlikte otomatik gizlenir (kategori listesi açıkken gizlenmez)
    // kanal değişince (CH+/- ya da seçim) hızlı panel ve liste kapanır
    LaunchedEffect(ui.curIndex) { ui.quickPanel = false }
    LaunchedEffect(ui.showControls, ui.overlay, focusedKey, ui.infoOnly, showSubMenu, showTrackMenu, ui.channelMenuFor) {
        if (ui.showControls && !ui.overlay && !showSubMenu && !showTrackMenu && ui.channelMenuFor == null) {
            delay(if (ui.infoOnly) 3500 else 5000)
            if (!ui.overlay && !showSubMenu && !showTrackMenu && ui.channelMenuFor == null) ui.showControls = false
        }
    }
    // 5 sn sarım göstergesi
    var toastVisible by remember { mutableStateOf(false) }
    LaunchedEffect(ui.seekToastId) { if (ui.seekToastId > 0) { toastVisible = true; delay(1200); toastVisible = false } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { c ->
            PlayerView(c).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
            }
        }, update = {
                it.player = player; it.resizeMode = resize
                it.subtitleView?.let { sv ->
                    sv.setStyle(androidx.media3.ui.CaptionStyleCompat(android.graphics.Color.WHITE, 0x99000000.toInt(), 0, androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
                    sv.setFractionalTextSize(listOf(0.05f, 0.065f, 0.085f)[subSize])
                }
            }, onRelease = { it.player = null }, modifier = Modifier.fillMaxSize())

        if (error.isNotBlank()) Text(error, color = Accent, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center).padding(30.dp))

        if (ui.showControls) {
            // bilgi çubuğu (MyDream: sol altta kanal bilgisi, sağ altta saat/tarih/çözünürlük)
            val vs = player.videoSize
            val res = if (vs.width > 0) "${vs.width}X${vs.height}" else "…"
            if (!ui.infoOnly) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 22.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (logo.isNotBlank()) AsyncImage(model = logo, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(5.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    val num = if (live && ui.curIndex >= 0) "%04d | ".format(ui.curIndex + 1) else ""
                    Text(num + title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val catName = LiveCache.cats.firstOrNull { it.id == ui.channels.getOrNull(ui.curIndex)?.categoryId }?.name ?: category
                    Text((if (live) (if (epg.isBlank()) "EPG Bilgisi Yok" else epg) else catName) + (if (catName.isNotBlank()) "   ·   Kategori: $catName" else ""),
                        color = Color.LightGray, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(clock + "  " + java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date()), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(res, color = Cyan, fontSize = 13.sp)
                }
            }
            else Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 22.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (logo.isNotBlank()) AsyncImage(model = logo, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(5.dp)))
                Spacer(Modifier.width(12.dp))
                val num = if (live && ui.curIndex >= 0) "%04d | ".format(ui.curIndex + 1) else ""
                Column(Modifier.weight(1f)) {
                    Text(num + title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!live && dur > 0) Text("${fmt(pos)} / ${fmt(dur)}", color = Color.LightGray, fontSize = 14.sp)
                }
                Text(clock, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            // alt kumanda çubuğu (kanal değişince yalnız bilgi çubuğu)
            Column(Modifier.align(Alignment.BottomCenter).offset(y = (-64).dp).fillMaxWidth().padding(horizontal = 22.dp)) {
                if (!live && dur > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(pos), color = Color.White, fontSize = 14.sp)
                        Slider(value = pos.toFloat(), onValueChange = { player.seekTo(it.toLong()) },
                            valueRange = 0f..dur.toFloat(), colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan),
                            // çubuk odaktayken her ◄► basışı 1 dakika atlar
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp).focusRequester(seekReq)
                            .onFocusChanged { if (it.isFocused) focusedKey++ }
                            .onKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (e.nativeKeyEvent.keyCode) {
                                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { ui.seek(60000); focusedKey++; true }
                                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { ui.seek(-60000); focusedKey++; true }
                                    else -> false
                                }
                            })
                        Text(fmt(dur), color = Color.White, fontSize = 14.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    if (live && ui.channels.isNotEmpty()) {
                        ActionButton("◀ Kanal", { onPickChannel((ui.curIndex - 1 + ui.channels.size) % ui.channels.size) })
                    } else {
                        ActionButton("⏪ -1dk", { ui.seek(-60000) })
                        ActionButton("⏪ -30sn", { ui.seek(-30000) })
                    }
                    if (live) {
                        val curCh = ui.channels.getOrNull(ui.curIndex)
                        var favOn by remember { mutableStateOf(false) }
                        LaunchedEffect(ui.curIndex, curCh?.id) { favOn = curCh != null && Prefs.isFav(ctx, curCh) }
                        ActionButton(if (favOn) "★ Favoriden Çıkar" else "★ Favoriye Ekle", {
                            curCh?.let { Prefs.toggleFavItem(ctx, it); favOn = Prefs.isFav(ctx, it) }
                        }, requester = playReq)
                    } else
                    ActionButton(if (playing) "⏸ Durdur" else "▶ Oynat", { if (player.isPlaying) player.pause() else player.play() }, requester = if (live || dur <= 0) playReq else null)
                    if (live && ui.channels.isNotEmpty()) {
                        ActionButton("Kanal ▶", { onPickChannel((ui.curIndex + 1) % ui.channels.size) })
                    } else {
                        ActionButton("⏩ +30sn", { ui.seek(30000) })
                        ActionButton("⏩ +1dk", { ui.seek(60000) })
                    }
                    if (!live) ActionButton("Hız ${speed}x", {
                        val n = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        speed = n[(n.indexOf(speed) + 1).mod(n.size)]
                        player.setPlaybackSpeed(speed)
                    })
                    // ana ekrana dön (oynatıcıyı kapat, menüye geri dön)
                    ActionButton("⌂ Ana Sayfa", { (ctx as? PlayerActivity)?.exitByUser() })
                    ActionButton(listOf("Ekran: Uyarla", "Ekran: Doldur", "Ekran: Geril", "Ekran: Kırp")[resize], { resize = (resize + 1) % 4 })
                    if (live) ActionButton(if (ui.overlay) "⛶ Tam Ekran" else "☰ Liste (OK)", { ui.overlay = !ui.overlay; ui.showControls = true })
                    ActionButton("Altyazı", { showSubMenu = true })
                    ActionButton("Kalite / Ses", { showTrackMenu = true })
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        // kontroller kapalıyken yan tuşla sarım: kısa gösterge
        if (toastVisible && !ui.showControls) {
            val d = ui.seekToast
            Box(Modifier.align(Alignment.TopCenter).padding(top = 60.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000))
                .padding(horizontal = 22.dp, vertical = 14.dp)) {
                Text((if (d < 0) "⏪ ${-d / 1000} sn" else "⏩ ${d / 1000} sn") + "   " + fmt(pos) + (if (dur > 0) " / " + fmt(dur) else ""),
                    color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }

        // sağ hızlı panel: üstte yan yana "Son Kanallar | Favoriler" sekmeleri
        if (live && ui.quickPanel) {
            var favs by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var recent by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var tab by remember { mutableStateOf(0) } // 0 = Son Kanallar, 1 = Favoriler
            LaunchedEffect(ui.quickPanel, ui.curIndex) {
                if (ui.quickPanel) {
                    favs = Prefs.favItems(ctx).filter { it.kind == StreamKind.LIVE }
                    val cur = ui.channels.getOrNull(ui.curIndex)
                    recent = (listOfNotNull(cur) + ui.recent.toList() + Prefs.history(ctx).filter { it.kind == StreamKind.LIVE })
                        .distinctBy { it.id }.filter { it.id != cur?.id }.take(10)
                }
            }
            val qpFirst = remember { FocusRequester() }
            val tabReq = remember { FocusRequester() }
            LaunchedEffect(ui.quickPanel) { delay(60); runCatching { qpFirst.requestFocus() } }
            val list = if (tab == 0) recent else favs
            Column(Modifier.align(Alignment.TopEnd).fillMaxHeight(0.9f).fillMaxWidth(0.5f).widthIn(max = 680.dp)
                .background(Color(0xE6111317)).padding(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusCard({ tab = 0 }, Modifier.weight(1f), tabReq, RoundedCornerShape(8.dp)) {
                        Text("Son Kanallar (${recent.size})", color = if (tab == 0) Cyan else Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                            maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp))
                    }
                    FocusCard({ tab = 1 }, Modifier.weight(1f), null, RoundedCornerShape(8.dp)) {
                        Text("★ Favoriler (${favs.size})", color = if (tab == 1) Color(0xFFFFD54F) else Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                            maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (list.isEmpty()) item {
                        Text(if (tab == 0) "Henüz kanal değiştirmediniz." else "Henüz favori kanal yok. Kanal listesinde kanal üzerinde basılı tutun, seçeneklerden ☆ Favoriye ekle seçin.",
                            color = Color.Gray, fontSize = 14.sp, modifier = Modifier.padding(8.dp))
                    }
                    itemsIndexed(list, key = { i, c -> "qp-$tab-${c.id}-$i" }) { i, ch ->
                        FocusCard({ ui.quickPanel = false; onPickItem(ch) }, Modifier.fillMaxWidth(), if (i == 0 && tab == 0) qpFirst else null, RoundedCornerShape(6.dp)) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (ch.icon.isNotBlank()) AsyncImage(model = ch.icon, contentDescription = null,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)))
                                Spacer(Modifier.width(12.dp))
                                Text(ch.name, color = Color.White, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Kategoriler + kanallar katmanı (OK ile açılır)
        if (live && ui.channels.isNotEmpty() && ui.overlay) {
            // ilk açılışta oynayan kanalın kategorisi seçili gelir (MyDream: "Kategori: [x/y]")
            var pcat by remember { mutableStateOf(ui.channels.getOrNull(ui.curIndex)?.categoryId ?: "") }
            var favVer by remember { mutableIntStateOf(0) }
            val all = LiveCache.all.takeIf { it.isNotEmpty() } ?: ui.channels
            val favIds = remember(favVer) { Prefs.favIds(ctx) }
            val favList = remember(favVer, all) { all.filter { "LIVE-${it.id}" in favIds } }
            val list = when {
                pcat == FAV_CAT -> favList
                pcat.isBlank() -> all
                else -> all.filter { it.categoryId == pcat }
            }
            val curId = ui.channels.getOrNull(ui.curIndex)?.id
            val catName = when (pcat) { FAV_CAT -> "Favorilerim" ; "" -> "Tüm Kanallar"; else -> LiveCache.cats.firstOrNull { it.id == pcat }?.name ?: "Tüm Kanallar" }
            val state = rememberLazyListState()
            val chReq = remember { FocusRequester() }
            val focusIdx = remember(pcat, list, curId) { list.indexOfFirst { it.id == curId }.coerceAtLeast(0) }
            LaunchedEffect(list.size) { focusIdx.takeIf { it >= 0 }?.let { state.scrollToItem(it) } }
            LaunchedEffect(pcat) {
                delay(120)
                // kategori seçilince odak oynayan kanalın üzerinde başlar; ◄ ile kategorilere geçilir
                runCatching { chReq.requestFocus() }
            }
            val curCh = ui.channels.getOrNull(ui.curIndex)
            val curFav = curCh != null && "LIVE-${curCh.id}" in favIds
            LaunchedEffect(Unit) { if (ui.overlayFor < 0) ui.overlayFor = curId ?: -1L }
            Row(Modifier.align(Alignment.TopStart).fillMaxHeight(0.86f).widthIn(max = 1000.dp)
                .background(Color(0xB3111317)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.width(230.dp)) {
                    Text("Kategori", color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        item { SmallCard("★ Favorilerim (${favList.size})", pcat == FAV_CAT) { pcat = FAV_CAT } }
                        item { SmallCard("Tüm Kanallar", pcat.isBlank()) { pcat = "" } }
                        itemsIndexed(LiveCache.cats, key = { _, c -> c.id }) { _, c -> SmallCard(c.name, pcat == c.id) { pcat = c.id } }
                    }
                }
                Column(Modifier.width(400.dp)) {
                    Text("Kanallar ($(list.size))  ·  $catName", color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                    if (curCh != null) FocusCard({ Prefs.toggleFavItem(ctx, curCh); favVer++ }, Modifier.fillMaxWidth(), null, RoundedCornerShape(6.dp)) {
                        Text((if (curFav) "★ Favoriden çıkar" else "☆ Bu kanalı favoriye ekle") + "  ·  ${curCh.name}", color = Color(0xFFFFD54F), fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    }
                    LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        itemsIndexed(list, key = { i, it -> "${pcat}-${it.id}-$i" }) { i, ch ->
                            val isCur = ch.id == curId
                            var fv by remember(ch.id, favVer) { mutableStateOf("LIVE-${ch.id}" in favIds) }
                            // kanal üstünde OK'yi basılı tutunca (yanıp sönmeden) seçenek menüsü açılır
                            val holdMod = Modifier.fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) ui.overlayFocus = ch }
                                .onKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount >= 2 &&
                                        e.nativeKeyEvent.keyCode in setOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER)) {
                                        ui.channelMenuFor = ch; true
                                    } else false
                                }
                            FocusCard({
                                if (ui.overlayFor == ch.id && isCur) {
                                    // aynı kanala ikinci kez basınca: tam ekran
                                    ui.overlay = false; ui.showControls = false
                                } else {
                                    // ilk basış: kanal hemen değişir, liste ekranda kalır
                                    LiveCache.list = list; LiveCache.index = i; onPickChannel(i); ui.overlayFor = ch.id
                                }
                            }, holdMod, if (i == focusIdx) chReq else null, RoundedCornerShape(6.dp)) {
                                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (fv) Text("★ ", color = Color(0xFFFFD54F), fontSize = 15.sp)
                                    Text("%03d".format(i + 1), color = if (isCur) Color.White else Cyan, fontWeight = FontWeight.Bold, modifier = Modifier.width(46.dp))
                                    Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                                        color = if (isCur) Cyan else Color.White)
                                }
                            }
                        }
                    }
                }
            }
            // kumandayı göster
            Text("OK: izle / tekrar OK: tam ekran   Basılı tut / KIRMIZI: seçenekler   ◄: kategoriler   CH+/CH-: kanal   Geri: kapat", color = Color.LightGray,
                fontSize = 13.sp, modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 6.dp).background(Color(0x99000000)).padding(6.dp))
        }

        ui.channelMenuFor?.let { ch ->
            MenuDialog("Kanal: ${ch.name}", onClose = { ui.channelMenuFor = null }, swallowMs = 900) { close ->
                ActionButton("▶  İzle", { close(); ui.overlay = false; ui.showControls = false })
                ActionButton((if ("LIVE-${ch.id}" in Prefs.favIds(ctx)) "★  Favoriden çıkar" else "☆  Favoriye ekle"), {
                    Prefs.toggleFavItem(ctx, ch)
                    android.widget.Toast.makeText(ctx, if (Prefs.isFav(ctx, ch)) "★ Favorilere eklendi" else "Favoriden çıkarıldı", android.widget.Toast.LENGTH_SHORT).show()
                    ui.channelMenuFor = null
                })
                ActionButton("Harici oynatıcı", { ui.channelMenuFor = null; onExternal(ch) })
                ActionButton("Bilgi (EPG / saat)", { ui.channelMenuFor = null; ui.overlay = false; ui.infoOnly = true; ui.showControls = true })
                ActionButton("Kapat", { ui.channelMenuFor = null })
            }
        }
        if (showSubMenu) MenuDialog("Altyazı", onClose = { showSubMenu = false }) { close ->
            val hasEmbedded = embeddedTracks(tracks, androidx.media3.common.C.TRACK_TYPE_TEXT).isNotEmpty()
            if (!hasEmbedded && subFiles.isEmpty()) MenuOption("Bu yayında altyazı yok", "Film/dizinin dosyasında gömülü altyazı ya da harici altyazı bulunamadı.", true) { }
            if (hasEmbedded) MenuOption("Gömülü altyazı (filmin içinde)", "Dili: " + langName(embeddedTracks(tracks, androidx.media3.common.C.TRACK_TYPE_TEXT).firstOrNull()?.first), subSel == -2) { subSel = -2; close() }
            subFiles.forEachIndexed { i, pair ->
                val lang = subtitleUrls.firstOrNull { it.second == pair.first }?.first ?: "Dil ${i + 1}"
                MenuOption(langName(lang).ifBlank { lang } + " altyazı", lang, subSel == i) { subSel = i; close() }
            }
            MenuOption("Altyazı kapalı", on = subSel == -1) { subSel = -1; close() }
            Text("Altyazı yazı boyutu", color = Color.LightGray, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Küçük", "Orta", "Büyük").forEachIndexed { i, n ->
                    FocusCard({ subSize = i }, Modifier, null, RoundedCornerShape(10.dp)) {
                        Text(n, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (subSize == i) Cyan else Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp))
                    }
                }
            }
        }
        if (showTrackMenu) MenuDialog("Ses / Kalite", onClose = { showTrackMenu = false }) { close ->
            val audios = embeddedTracks(tracks, androidx.media3.common.C.TRACK_TYPE_AUDIO)
            Text("SES", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (audios.isEmpty()) Text("Ses bilgisi alınıyor… (tek ses parçası otomatik oynatılıyor)", color = Color.LightGray, fontSize = 14.sp)
            audios.distinctBy { it.first }.forEach { (name, group) ->
                val on = player.trackSelectionParameters.overrides.containsKey(group.mediaTrackGroup)
                MenuOption(langName(name).ifBlank { "Ses" }, name, on) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, false)
                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0)).build(); close()
                }
            }
            Text("GÖRÜNTÜ KALİTESİ", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
            embeddedTracks(tracks, androidx.media3.common.C.TRACK_TYPE_VIDEO).distinctBy { it.first }.forEach { (name, group) ->
                val on = player.trackSelectionParameters.overrides.containsKey(group.mediaTrackGroup)
                MenuOption(name, on = on) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0)).build(); close()
                }
            }
            MenuOption("Otomatik (en yüksek kalite)", "Sunucunun verdiği en iyi ses ve görüntü", false) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO).clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO).build(); close()
            }
            ActionButton("Ekran modu: " + listOf("Uyarla", "Doldur", "Geril", "Kırp")[resize], { resize = (resize + 1) % 4 })
        }
    }
}

@Composable
private fun SmallCard(text: String, on: Boolean, onClick: () -> Unit) {
    FocusCard(onClick, Modifier.fillMaxWidth(), null, RoundedCornerShape(6.dp)) {
        Text(text, color = if (on) Cyan else Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp))
    }
}

const val FAV_CAT = "__fav__"

@Composable
private fun QuickRow(ch: StreamItem, first: Boolean, requester: FocusRequester?, onClick: () -> Unit) {
    FocusCard(onClick, Modifier.fillMaxWidth(), if (first) requester else null, RoundedCornerShape(6.dp)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ch.icon.isNotBlank()) AsyncImage(model = ch.icon, contentDescription = null,
                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(4.dp)))
            Spacer(Modifier.width(10.dp))
            Text(ch.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

private fun embeddedTracks(tracks: Tracks?, type: Int): List<Pair<String, Tracks.Group>> =
    tracks?.groups.orEmpty().filter { it.type == type }.flatMap { g ->
        (0 until g.length).map { i ->
            val f = g.getTrackSupport(i)
            val label = g.getTrackFormat(i).let { it.label ?: it.language ?: "Parça ${g.mediaTrackGroup.length}" }
            "$label (${if (f == androidx.media3.common.C.FORMAT_HANDLED) "HD" else "SD"})" to g
        }
    }

@Composable
private fun MenuDialog(title: String, onClose: () -> Unit = {}, swallowMs: Long = 700, content: @Composable androidx.compose.foundation.layout.ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(true) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    if (!open) return
    val doClose: () -> Unit = { open = false; onClose() }
    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
    val swallow = Modifier.onKeyEvent { android.os.SystemClock.uptimeMillis() - openedAt < swallowMs }
    androidx.compose.ui.window.Dialog(onDismissRequest = doClose) {
        androidx.compose.material3.Surface(color = BgDark, shape = RoundedCornerShape(18.dp), modifier = swallow) {
            Column(Modifier.padding(22.dp).widthIn(min = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Cyan)
                content { doClose() }
                ActionButton("Kapat", doClose, requester = first)
            }
        }
    }
}

private fun langName(code: String?): String {
    val c = code.orEmpty().lowercase().substringBefore('-').substringBefore('_')
    return when (c) {
        "tr", "tur", "turkish", "türkçe", "turkce" -> "Türkçe"
        "en", "eng", "english" -> "İngilizce"
        "de", "ger", "german", "deutsch" -> "Almanca"
        "ar", "ara", "arabic" -> "Arapça"
        "ru", "rus" -> "Rusça"
        "fr", "fre", "fra" -> "Fransızca"
        "es", "spa" -> "İspanyolca"
        "it", "ita" -> "İtalyanca"
        "az", "aze" -> "Azerice"
        "" -> ""
        else -> code.orEmpty()
    }
}

/** Menüde seçenek satırı: seçili olan ✔ ve vurgulu. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MenuOption(text: String, sub: String = "", on: Boolean, onClick: () -> Unit) {
    FocusCard(onClick, Modifier.fillMaxWidth(), null, RoundedCornerShape(10.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (on) "✔ " else "   ", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Column {
                Text(text, color = if (on) Cyan else Color.White, fontSize = 17.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                if (sub.isNotBlank()) Text(sub, color = Color.LightGray, fontSize = 13.sp)
            }
        }
    }
}

/** Harici altyazıyı (.srt) indirir; oynatıcı SRT okur. */
private val subHttp = OkHttpClient()
private fun downloadSub(ctx: android.content.Context, url: String, i: Int): File? = runCatching {
    val f = File(ctx.cacheDir, "sub_$i.srt")
    if (f.exists() && f.length() > 0) return f
    val body = subHttp.newCall(Request.Builder().url(url).build()).execute().use { it.body?.bytes() ?: return null }
    f.writeBytes(body); f
}.getOrNull()
