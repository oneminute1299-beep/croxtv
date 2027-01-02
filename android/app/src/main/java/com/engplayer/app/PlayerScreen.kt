package com.engplayer.app

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** Oynatıcıdaki kumanda tuşları için durum (MainActivity/PlayerActivity tarafından yönetilir). */
class PlayerUi {
    /** mini pencere (PiP) açıkken hiçbir buton/yazı gösterilmez */
    var isPip by mutableStateOf(false)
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
    /** Listedeki seçim sırası; aynı numaralı kanal seçilse de yayının yenilenmesini sağlar. */
    var curSeq by mutableIntStateOf(0)
    /** Film/dizide kaldığı yerden sarma tamamlandı mı (0 konumunun kaydı silmesini önler). */
    var resumed by mutableStateOf(false)
    /** Kanal listesinde yazılan numara göstergesi. */
    var numIndicator by mutableStateOf("")
    /** Alt butona her dokunuşta artar. */
    var actTick by mutableIntStateOf(0)
    /** TV: ilerleme çubuğu odakta mı (odaktayken ◄► 30 sn sarar, 5 sn değil). */
    var barFocused by mutableStateOf(false)
    var channels: List<StreamItem> = emptyList()
    /** Bu oturumda izlenen kanallar (en yeni başta) — "Son 10 Kanal" paneli için. */
    val recent: MutableList<StreamItem> = java.util.Collections.synchronizedList(mutableListOf())
    var player: ExoPlayer? = null
    /** Oynayan yayın (favori / harici oynatıcı için). */
    var curItem by mutableStateOf<StreamItem?>(null)
    /** Her tuş basışı/odak değişiminde artar; kumanda gizleme süresi buradan baştan sayar. */
    var lastAct by mutableIntStateOf(0)
    fun seek(ms: Long) { player?.let { it.seekTo((it.currentPosition + ms).coerceAtLeast(0)) } }
    fun seekToMs(ms: Long) { player?.let { it.seekTo(ms.coerceIn(0, maxOf(0, it.duration))) } }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
fun PlayerScreen(
    ui: PlayerUi, url: String, title: String, category: String, logo: String, live: Boolean,
    epg: String, clock: String, onPickChannel: (Int) -> Unit, onPickItem: (StreamItem) -> Unit, onExternal: (StreamItem) -> Unit,
    subtitleUrls: List<Pair<String, String>>, onGiveUp: () -> Unit = {}
) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf("") }
    var retryKey by remember { mutableIntStateOf(0) }
    var retryCount by remember { mutableIntStateOf(0) }
    val latestRetry = rememberUpdatedState(retryCount)
    val player = remember {
        // hızlı geçiş: küçük başlangıç tamponu (canlı 0,5 sn, film/dizi 1 sn)
        val loadControl = if (live) DefaultLoadControl.Builder()
            .setBufferDurationsMs(1000, 12000, 500, 1000).build()
            else DefaultLoadControl.Builder().setBufferDurationsMs(1500, 50000, 750, 1500).build()
        // önizlemeden gelindiyse aynı oynatıcı devralınır (kararma/yeniden bağlanma yok)
        PlayerHandoff.take(url) ?: ExoPlayer.Builder(ctx).setLoadControl(loadControl).build().also { PlayerHandoff.register(it) }.apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = if (live) "Yayın yeniden bağlanıyor..." else "Yayın oynatılamadı: ${e.message}"
                    if (live || latestRetry.value < 3) { retryCount++; retryKey++ }
                    else onGiveUp()
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) error = ""
                }
            })
        }
    }
    // oynatıcıdan çıkılınca bağlantı HEMEN kesilir (panelle takılı kalmaz)
    DisposableEffect(player) { ui.player = player; onDispose { ui.player = null; PlayerHandoff.unregister(player); PlayerHandoff.give(player) } }
    // -1 = kapalı, -2 = gömülü, >=0 = harici altyazı
    var subSel by remember { mutableIntStateOf(-1) }
    val subFiles = remember(subtitleUrls) { subtitleUrls.mapIndexed { i, (_, u) -> u to downloadSub(ctx, u, i) }.filter { it.second != null } }
    // internetten bulunan Türkçe altyazılar (panelde altyazı yoksa)
    val webSubs = remember { mutableStateListOf<Pair<String, java.io.File>>() }
    val allSubs = remember(subFiles.toList(), webSubs.toList()) { subFiles + webSubs.toList() }
    var subSearching by remember { mutableStateOf(false) }
    var subErr by remember { mutableStateOf("") }
    var subHits by remember { mutableStateOf<List<SubSearch.Hit>>(emptyList()) }
    val subScope = rememberCoroutineScope()
    LaunchedEffect(url, retryKey, subSel) {
        if (url.isBlank()) { error = "Geçersiz yayın adresi"; return@LaunchedEffect }
        if (retryKey > 0) delay(1500)
        if (retryKey == 0) retryCount = 0
        if (retryKey == 0 && PlayerHandoff.mediaId(player) == url && player.playbackState != Player.STATE_IDLE) {
            player.volume = 1f; player.playWhenReady = true; return@LaunchedEffect // devralınan yayın: yeniden hazırlanmaz
        }
        // kanal/film değişince eski yayının bağlantısı hemen kesilir (eski kanal takılı kalmasın)
        if (player.currentMediaItem != null) { runCatching { player.stop(); player.clearMediaItems() } }
        val resumeAt = player.currentPosition
        val b = MediaItem.Builder().setUri(url).setMediaId(url).setMimeType(
            if (url.contains(".m3u8", true) || url.contains("type=m3u", true)) MimeTypes.APPLICATION_M3U8 else null)
        if (subSel >= 0) allSubs.getOrNull(subSel)?.second?.let { f ->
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
    val phone = BuildConfig.PHONE
    var locked by remember { mutableStateOf(false) }
    var lockHint by remember { mutableStateOf(false) }
    var gest by remember { mutableStateOf("") }
    val gScope = rememberCoroutineScope()
    LaunchedEffect(gest) { if (gest.isNotBlank()) { delay(1000); gest = "" } }
    BackHandler {
        if (locked) { locked = false; return@BackHandler }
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
    // kumanda açılınca odak "▶ Oynat / Durdur" üzerinde başlar (ilerleme çubuğu yok)
    LaunchedEffect(ui.showControls) { if (ui.showControls && !ui.infoOnly && !ui.overlay) { delay(80); runCatching { playReq.requestFocus() } } }
    // 5 sn hareketsizlikte otomatik gizlenir (kategori listesi açıkken gizlenmez)
    // kanal değişince (CH+/- ya da seçim) hızlı panel ve liste kapanır
    LaunchedEffect(ui.curIndex) { ui.quickPanel = false }
    // her basışta süre baştan başlar; 5 sn tuşa basılmazsa gizlenir
    LaunchedEffect(ui.showControls, ui.overlay, focusedKey, ui.infoOnly, PlayAct.tick, showSubMenu, showTrackMenu, ui.channelMenuFor, ui.lastAct) {
        if (ui.showControls && !ui.overlay && !ui.infoOnly && !showSubMenu && !showTrackMenu && ui.channelMenuFor == null) {
            // canlıda alt buton geri tuşuna basılana kadar açık kalır
            if (live) return@LaunchedEffect
            // film/dizi: her sarmadan sonra süre yenilenir, 12 sn sonra alt butonlar + sarma butonları kapanır
            delay(12000)
            if (!ui.overlay && !showSubMenu && !showTrackMenu && ui.channelMenuFor == null) { ui.showControls = false; ui.barFocused = false }
        }
    }
    // kanal değişince çıkan kanal adı çubuğu: her kanal değişiminde sıfırdan 4 sn sonra kaybolur
    LaunchedEffect(ui.infoOnly, ui.curSeq, ui.curIndex, title, ui.overlay, ui.lastAct) {
        if (ui.showControls && ui.infoOnly && !ui.overlay) {
            delay(if (live) 4000 else 3000) // film/dizi: çubuk 3 sn sonra kaybolur
            if (ui.infoOnly && !ui.overlay && !ui.barFocused) { ui.showControls = false; ui.infoOnly = false }
        }
    }
    // 5 sn sarım göstergesi
    var toastVisible by remember { mutableStateOf(false) }
    LaunchedEffect(ui.seekToastId) { if (ui.seekToastId > 0) { toastVisible = true; delay(1200); toastVisible = false } }

    val toggleControls = { if (!ui.showControls || ui.infoOnly) { ui.showControls = true; ui.infoOnly = false } else ui.showControls = false }
    fun seekPhone(ms: Long) {
        if (live || dur <= 0) return
        pos = (player.currentPosition + ms).coerceIn(0L, dur); player.seekTo(pos)
        // sarma sonrası yalnız ilerleme çubuğu kalır, 5 sn sonra kaybolur
        ui.showControls = true; ui.infoOnly = true; ui.lastAct++
        gest = (if (ms >= 0) "⏩ +" else "⏪ ") + (ms / 1000) + " sn"
    }
    Box(Modifier.fillMaxSize().background(Color.Black)
        .pointerInput(phone, locked, live) {
            if (!phone || locked) { detectTapGestures { if (locked) { lockHint = true; gScope.launch { delay(3000); lockHint = false } } else toggleControls() }; return@pointerInput }
            // telefon: dokunma SARMAZ. 1. dokun: ilerleme çubuğu + başlık, 2. dokun: kapat, uzun bas: kumanda
            detectTapGestures(
                onLongPress = { ui.showControls = true; ui.infoOnly = false },
                onTap = { if (live) toggleControls()
                    else if (ui.showControls && !ui.infoOnly) { ui.showControls = false; ui.infoOnly = false }
                    else { ui.showControls = true; ui.infoOnly = true; ui.lastAct++ } },
                onDoubleTap = { off -> if (!live && dur > 0) { val left = off.x < size.width / 2f; ui.seek(if (left) -5000 else 5000); ui.lastAct++ } })
        }
        .pointerInput(phone, locked, live, dur) {
            if (!phone || locked || live) return@pointerInput
            val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val maxV = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            awaitEachGesture {
                val down = awaitFirstDown()
                var mode = 0; var acc = 0f; var last = down.position
                var startPos = 0L; var startVol = 0; var startBri = -1f
                val act = ctx as? android.app.Activity
                val w = size.width.toFloat(); val h = size.height.toFloat()
                var seekTo = -1L
                while (true) {
                    val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: break
                    if (!ch.pressed) { if (mode != 0) ch.consume(); break }
                    val dx = ch.position.x - last.x; val dy = ch.position.y - last.y; last = ch.position
                    if (mode == 0) {
                        val ax = ch.position.x - down.position.x; val ay = ch.position.y - down.position.y
                        if (kotlin.math.abs(ax) > 24 || kotlin.math.abs(ay) > 24) {
                            mode = when {
                                kotlin.math.abs(ax) > kotlin.math.abs(ay) -> 0
                                down.position.x > w / 2 -> 2
                                else -> 3
                            }
                            startPos = pos; startVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                            startBri = act?.window?.attributes?.screenBrightness ?: -1f
                        }
                    }
                    when (mode) {
                        1 -> if (dur > 0) {
                            acc += dx; seekTo = (startPos + (acc * dur / w).toLong()).coerceIn(0L, dur)
                            gest = (if (acc >= 0) "⏩ " else "⏪ ") + fmt(seekTo) + " / " + fmt(dur)
                        }
                        2 -> {
                            acc += dy
                            val v = (startVol - (acc / (h * 0.7f) * maxV)).toInt().coerceIn(0, maxV)
                            if (v != am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)) am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0)
                            gest = "Ses %" + (v * 100 / maxV.coerceAtLeast(1))
                        }
                        3 -> {
                            acc += dy
                            val b = ((if (startBri >= 0) startBri else 0.5f) - acc / (h * 0.7f)).coerceIn(0.02f, 1f)
                            act?.window?.let { win -> val lp = win.attributes; lp.screenBrightness = b; win.attributes = lp }
                            gest = "Parlaklık %" + (b * 100).toInt()
                        }
                    }
                    if (mode != 0) ch.consume()
                }
                if (mode == 1 && seekTo >= 0) { pos = seekTo; player.seekTo(seekTo); ui.lastAct++ }
                if (mode != 0) gScope.launch { delay(700); gest = "" }
            }
        }) {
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

        // kanal adı/saat SOL ÜSTTE; butonlar en altta ince şeritte
        if (ui.showControls && !ui.infoOnly && !ui.isPip) {
            val vs = player.videoSize
            val res = if (vs.width > 0) "${vs.width}X${vs.height}" else "…"
            val catName = LiveCache.cats.firstOrNull { it.id == ui.channels.getOrNull(ui.curIndex)?.categoryId }?.name ?: category
            val num = if (live && ui.curIndex >= 0) "%04d | ".format(ui.curIndex + 1) else ""
            Row(Modifier.align(Alignment.TopStart).padding(16.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xB3000000)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (logo.isNotBlank()) AsyncImage(model = logo, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(5.dp)))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(num + title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (BuildConfig.PHONE) 24.sp else 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = if (BuildConfig.PHONE && live) Modifier.widthIn(max = 620.dp).basicMarquee(initialDelayMillis = 1000, repeatDelayMillis = 2500) else Modifier)
                    val sub = if (live) (if (epg.isBlank()) "EPG Bilgisi Yok" else epg) else (if (dur > 0) "${fmt(pos)} / ${fmt(dur)}" else "")
                    Text(sub + (if (catName.isNotBlank()) "  ·  $catName" else ""), color = Color.LightGray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(16.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(clock + "  " + java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date()), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(res, color = Cyan, fontSize = 12.sp)
                }
            }
        }
        // ---- telefon: kilit butonu, kilitliyken açma, hareket göstergesi ----
        if (phone && !ui.isPip) {
            if (locked) {
                if (lockHint) Box(Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000))
                    .clickable { locked = false; lockHint = false }.padding(horizontal = 22.dp, vertical = 14.dp)) {
                    Text("Ekran kilidi açık mı kalsın? Dokunun: kilidi aç", color = Color.White, fontSize = 15.sp)
                } else Box(Modifier.align(Alignment.TopEnd).padding(14.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color(0x88000000)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("Kilitli · iki kez dokunun", color = Color.White, fontSize = 12.sp)
                }
            } else if (ui.showControls && !ui.infoOnly && !ui.overlay) {
                Box(Modifier.align(Alignment.TopEnd).padding(14.dp).clip(RoundedCornerShape(20.dp)).background(Color(0x99000000))
                    .clickable { locked = true; ui.showControls = false; ui.infoOnly = false }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text("Ekranı kilitle", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (gest.isNotBlank()) Box(Modifier.align(Alignment.Center).clip(RoundedCornerShape(10.dp)).background(Color(0xB3000000))
                .padding(horizontal = 18.dp, vertical = 10.dp)) { Text(gest, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
        // kanal değişince yalnız SOL ÜSTTE kanal adı (alt butonlar çıkmaz)
        if (ui.showControls && ui.infoOnly && !ui.overlay && !ui.isPip) {
            val num = if (live && ui.curIndex >= 0) "%04d | ".format(ui.curIndex + 1) else ""
            Column(Modifier.align(Alignment.TopStart).padding(16.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xB3000000)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (logo.isNotBlank()) AsyncImage(model = logo, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(5.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text(num + title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (BuildConfig.PHONE) 24.sp else 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = if (BuildConfig.PHONE && live) Modifier.widthIn(max = 620.dp).basicMarquee(initialDelayMillis = 1000, repeatDelayMillis = 2500) else Modifier)
                }
                if (live) Text(if (epg.isBlank()) "EPG Bilgisi Yok" else epg, color = Color.LightGray, fontSize = 13.sp, maxLines = 1)
                else if (dur > 0) Text("${fmt(pos)} / ${fmt(dur)}", color = Color.LightGray, fontSize = if (BuildConfig.PHONE) 17.sp else 13.sp, maxLines = 1)
            }
            // film/dizi: başlayınca yalnız ince ilerleme çubuğu (alt butonlar yok)
            if (!live && dur > 0) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt(pos), color = Color.White, fontSize = if (BuildConfig.PHONE) 18.sp else 14.sp, fontWeight = FontWeight.Bold)
                    if (phone) Box(Modifier.weight(1f).padding(horizontal = 12.dp).height(32.dp)
                        .pointerInput(dur) {
                            detectHorizontalDragGestures(onDragStart = { ui.lastAct++ },
                                onHorizontalDrag = { c, _ -> if (size.width > 0) { ui.seekToMs((c.position.x / size.width * dur).toLong()); ui.lastAct++ } })
                        }.pointerInput(dur) { detectTapGestures { o -> if (size.width > 0) { ui.seekToMs((o.x / size.width * dur).toLong()); ui.lastAct++ } } },
                        contentAlignment = Alignment.Center) {
                        androidx.compose.material3.LinearProgressIndicator(progress = { (pos.toFloat() / dur).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(10.dp), color = Cyan, trackColor = Color(0x66FFFFFF))
                    } else {
                        // TV: çubuk odaklanabilir; ◄ ► ile 10 sn sar, basılı tutunca hızlanır
                        var barF by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { delay(120); runCatching { seekReq.requestFocus() } }
                        DisposableEffect(Unit) { onDispose { ui.barFocused = false } }
                        LaunchedEffect(barF) { if (!barF) runCatching { seekReq.requestFocus() } } // odak çubukta kalsın (çıkınca sıfırlanır)
                        Row(Modifier.weight(1f).padding(horizontal = 12.dp).height(40.dp)
                            .focusRequester(seekReq).onFocusChanged { barF = it.isFocused; ui.barFocused = it.isFocused; if (it.isFocused) ui.lastAct++ }
                            .onKeyEvent { e ->
                                val k = e.nativeKeyEvent.keyCode
                                if (e.type == KeyEventType.KeyDown && (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT || k == android.view.KeyEvent.KEYCODE_DPAD_LEFT)) {
                                    // basılı tutunca hızlanır: 30 sn → 1 dk → 2 dk
                                    val n = e.nativeKeyEvent.repeatCount
                                    val step = when { n < 8 -> 30000L; n < 20 -> 60000L; else -> 120000L }
                                    ui.seek(if (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) step else -step); ui.lastAct++; true } else false }
                            .focusable(),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("◄ ", color = if (barF) Cyan else Color(0x66FFFFFF), fontSize = 18.sp)
                            androidx.compose.material3.LinearProgressIndicator(progress = { (pos.toFloat() / dur).coerceIn(0f, 1f) },
                                modifier = Modifier.weight(1f).height(if (barF) 16.dp else 8.dp), color = Cyan, trackColor = Color(0x66FFFFFF), gapSize = 0.dp)
                            Text(" ►", color = if (barF) Cyan else Color(0x66FFFFFF), fontSize = 18.sp)
                            if (barF) Text("  ◄► sarma", color = Cyan, fontSize = 13.sp)
                        }
                    }
                    Text(fmt(dur), color = Color.White, fontSize = if (BuildConfig.PHONE) 18.sp else 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        // alt kumanda şeridi: yalnız ◄ ile açılır. Film/dizide ilerleme çubuğu YOK (5 sn sarım kullanılır),
        // odak doğrudan "▶ Oynat / Durdur" butonunda başlar.
        if (ui.showControls && !ui.infoOnly && !ui.overlay && !ui.isPip) {
            val curItem = ui.curItem
            var favOn by remember { mutableStateOf(false) }
            LaunchedEffect(ui.curIndex, curItem) { favOn = curItem != null && Prefs.isFav(ctx, curItem) }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 16.dp, vertical = 6.dp)
                .onFocusChanged { PlayAct.hit() }) {
                if (!live && dur > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(pos), color = Color.White, fontSize = 13.sp)
                        androidx.compose.material3.LinearProgressIndicator(progress = { (pos.toFloat() / dur).coerceIn(0f, 1f) },
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(5.dp), color = Cyan, trackColor = Color(0xFF3A4048))
                        Text(fmt(dur), color = Color.White, fontSize = 13.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    SmallBtn(if (playing) "⏸ Durdur" else "▶ Devam et", { if (player.isPlaying) player.pause() else player.play() }, playReq)
                    if (live && ui.channels.isNotEmpty()) SmallBtn("◀ Kanal", { onPickChannel((ui.curIndex - 1 + ui.channels.size) % ui.channels.size) })
                    else if (phone) { SmallBtn("⏪ -5 sn", { ui.seek(-5000) }); SmallBtn("⏩ +5 sn", { ui.seek(5000) })
                        SmallBtn("⏪ -30 sn", { ui.seek(-30000) }); SmallBtn("⏪ -1 dk", { ui.seek(-60000) }) }
                    else { SmallBtn("⏪ -30sn", { ui.seek(-30000) }); SmallBtn("⏪ -1dk", { ui.seek(-60000) }) }
                    if (live && ui.channels.isNotEmpty()) SmallBtn("Kanal ▶", { onPickChannel((ui.curIndex + 1) % ui.channels.size) })
                    if (!phone) { SmallBtn("⏩ +30sn", { ui.seek(30000) }); SmallBtn("⏩ +1dk", { ui.seek(60000) }) }
                    else { SmallBtn("⏩ +30 sn", { ui.seek(30000) }); SmallBtn("⏩ +1 dk", { ui.seek(60000) }) }
                    if (!live) SmallBtn("Hız ${speed}x", {
                        val n = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        speed = n[(n.indexOf(speed) + 1).mod(n.size)]
                        player.setPlaybackSpeed(speed)
                    })
                    SmallBtn(if (favOn) "★ Favoriden Çıkar" else "★ Favoriye Ekle", { PlayAct.hit(); 
                        curItem?.let { Prefs.toggleFavItem(ctx, it); favOn = Prefs.isFav(ctx, it)
                            android.widget.Toast.makeText(ctx, if (Prefs.isFav(ctx, it)) "★ Favorilere eklendi" else "Favoriden çıkarıldı", android.widget.Toast.LENGTH_SHORT).show() }
                    })
                    if (live) SmallBtn("☰ Kanal Listesi", { ui.overlay = true; ui.showControls = false; ui.infoOnly = false })
                    SmallBtn("⌂ Ana Sayfa", { (ctx as? PlayerActivity)?.exitByUser() })
                    SmallBtn("✕ Gizle", { ui.showControls = false; ui.infoOnly = false })
                    SmallBtn(listOf("Ekran: Uyarla", "Ekran: Doldur", "Ekran: Geril", "Ekran: Kırp")[resize], { resize = (resize + 1) % 4 })
                    SmallBtn("Altyazı", { showSubMenu = true })
                    SmallBtn("Kalite / Ses", { showTrackMenu = true })
                    curItem?.let { SmallBtn("Harici Oynatıcı", { onExternal(it) }) }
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

        // numara yazılırken gösterge
        if (ui.numIndicator.isNotBlank()) Box(Modifier.align(Alignment.TopCenter).padding(top = 50.dp).clip(RoundedCornerShape(12.dp))
            .background(Color(0xE6000000)).padding(horizontal = 26.dp, vertical = 12.dp)) {
            Text("Kanal: ${ui.numIndicator}", color = Cyan, fontSize = 30.sp, fontWeight = FontWeight.Black)
        }

        // Kategoriler + kanallar katmanı (OK ile açılır)
        if (live && ui.channels.isNotEmpty() && ui.overlay && !ui.isPip) {
            // ilk açılışta oynayan kanalın kategorisi seçili gelir (MyDream: "Kategori: [x/y]")
            var pcat by remember { mutableStateOf(ui.channels.getOrNull(ui.curIndex)?.categoryId ?: "") }
            var pf by remember { mutableStateOf(Prefs.livePanel(ctx).takeIf { Panels.map.containsKey(it) } ?: "") }
            LaunchedEffect(pf) { Prefs.setLivePanel(ctx, pf) }
            var favVer by remember { mutableIntStateOf(0) }
            val all = LiveCache.all.takeIf { it.isNotEmpty() } ?: ui.channels
            val favIds = remember(favVer) { Prefs.favIds(ctx) }
            val favList = remember(favVer, all) { all.filter { "LIVE-${it.id}" in favIds } }
            val base = remember(pf, all) { if (pf.isBlank()) all else all.filter { Panels.ownerKey(it).let { k -> k.isBlank() || k == pf } } }
            val favBase = remember(favVer, base) { base.filter { "LIVE-${it.id}" in favIds } }
            val recent10 = remember(favVer, all) { (ui.recent.toList() + Prefs.history(ctx).filter { it.kind == StreamKind.LIVE })
                .map { h -> all.firstOrNull { it.name == h.name } ?: h }.distinctBy { it.name }.take(10) }
            val list = when {
                pcat == RECENT_CAT -> recent10
                pcat == FAV_CAT -> favBase
                pcat.isBlank() -> base
                else -> base.filter { it.categoryId == pcat }
            }
            val curId = ui.channels.getOrNull(ui.curIndex)?.id
            val catName = when (pcat) { RECENT_CAT -> "Son 10 Kanal"; FAV_CAT -> "Favorilerim" ; "" -> "Tüm Kanallar"; else -> LiveCache.cats.firstOrNull { it.id == pcat }?.name ?: "Tüm Kanallar" }
            val state = rememberLazyListState()
            val chReq = remember { FocusRequester() }
            val scope = rememberCoroutineScope()
            // kumandadan numara yazınca (ör. 12) bu listedeki 12. kanala atlanır
            var numBuf by remember { mutableStateOf("") }
            LaunchedEffect(numBuf) { ui.numIndicator = numBuf }
            LaunchedEffect(numBuf) {
                if (numBuf.isEmpty()) return@LaunchedEffect
                delay(1300)
                val n = numBuf.toIntOrNull() ?: 0
                numBuf = ""
                val idx = n - 1
                if (idx in list.indices) {
                    LiveCache.list = list; LiveCache.index = idx; onPickChannel(idx); ui.overlayFor = list[idx].id
                    runCatching { state.scrollToItem(idx) }
                } else {
                    android.widget.Toast.makeText(ctx, "Bu kategoride $n numaralı kanal yok (${list.size} kanal)", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            // Kanal listesi ilk açıldığında o anda oynayan kanal seçili kalsın.
            // Kullanıcı kategori seçerse (favori/son izlenen değil) listenin 2. kanalına odaklan.
            var categoryPicked by remember { mutableStateOf(false) }
            val currentInList = remember(list, curId) { list.indexOfFirst { it.id == curId } }
            val focusIdx = remember(pcat, list, curId, categoryPicked, pf) {
                if (categoryPicked && list.size > 1 && pcat != RECENT_CAT && pcat != FAV_CAT) 1
                else currentInList.takeIf { it >= 0 } ?: 0
            }
            var lastFocusI by remember(pcat) { mutableIntStateOf(-1) }
            LaunchedEffect(list.size, focusIdx) { if (list.isNotEmpty()) runCatching { state.scrollToItem(focusIdx.coerceIn(0, list.lastIndex)) } }
            LaunchedEffect(pcat, pf, focusIdx) {
                delay(120)
                runCatching { state.scrollToItem(focusIdx.coerceIn(0, (list.size - 1).coerceAtLeast(0))) }
                runCatching { chReq.requestFocus() }
            }
            val curCh = ui.channels.getOrNull(ui.curIndex)
            val curFav = curCh != null && "LIVE-${curCh.id}" in favIds
            LaunchedEffect(Unit) { if (ui.overlayFor < 0) ui.overlayFor = curId ?: -1L }
            val phOv = BuildConfig.PHONE
            var channelCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            Row(Modifier.align(Alignment.TopStart).padding(top = if (phOv) 0.dp else 36.dp)
                .fillMaxHeight(if (phOv) 1f else 0.86f).widthIn(max = if (phOv) 420.dp else 1000.dp)
                .background(Color(0xB3111317)).padding(10.dp)
                .onKeyEvent { e ->
                    val kc = e.nativeKeyEvent.keyCode
                    val d = when {
                        kc in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> kc - android.view.KeyEvent.KEYCODE_0
                        kc in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> kc - android.view.KeyEvent.KEYCODE_NUMPAD_0
                        else -> -1
                    }
                    false // kanal listesi açıkken rakamla atlama yok (tam ekranda yapılır)
                }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.width(if (BuildConfig.PHONE) 128.dp else 230.dp)) {
                    if (Panels.map.size > 1) {
                        Text("Panel", color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.width(220.dp).padding(bottom = 6.dp)) {
                            item { Box(Modifier.width(150.dp)) { SmallCard("Tümü", pf.isBlank()) { pf = ""; categoryPicked = false; pcat = "" } } }
                            val pls = Panels.map.values.toList()
                            items(count = pls.size) { idx -> val pl = pls[idx]; val k = Panels.key(pl)
                                Box(Modifier.width(if (BuildConfig.PHONE) 130.dp else 220.dp)) {
                                    SmallCard(Panels.shortName(pl), pf == k) { pf = k; categoryPicked = false; pcat = "" }
                                } }
                        }
                    }
                    val cCnt = remember(base) { base.groupingBy { it.categoryId }.eachCount() }
                    val visibleCats = remember(LiveCache.cats, pf) {
                        LiveCache.cats.filter { pf.isBlank() || Panels.ownerKeyCat(it.id).let { k -> k.isBlank() || k == pf } }
                    }
                    val categoryState = rememberLazyListState()
                    var categoryCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val selectedCategoryRow = when (pcat) {
                        FAV_CAT -> 0
                        RECENT_CAT -> 1
                        "" -> 2
                        else -> visibleCats.indexOfFirst { it.id == pcat }.let { if (it < 0) 2 else 4 + it }
                    }
                    val categoryInsetPx = with(LocalDensity.current) { 52.dp.toPx() }
                    LaunchedEffect(pcat, pf, visibleCats, lastFocusI, focusIdx) {
                        // Keep the selected category box at the same vertical level as the focused channel.
                        delay(120)
                        val cc = categoryCoords
                        val chC = channelCoords
                        val channelIndex = lastFocusI.takeIf { it >= 0 } ?: focusIdx
                        val channelItem = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == channelIndex }
                        if (cc != null && chC != null && channelItem != null) {
                            val wantedY = (chC.positionInRoot().y + channelItem.offset - cc.positionInRoot().y)
                                .coerceIn(0f, (categoryState.layoutInfo.viewportSize.height - categoryInsetPx).coerceAtLeast(0f))
                            runCatching { categoryState.scrollToItem(selectedCategoryRow, -wantedY.toInt()) }
                        } else {
                            runCatching { categoryState.animateScrollToItem((selectedCategoryRow - 1).coerceAtLeast(0)) }
                        }
                    }
                    Text("Kategori", color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                    LazyColumn(state = categoryState, verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.onGloballyPositioned { categoryCoords = it }) {
                        item { CategoryCard("★ Favorilerim (${favBase.size})", pcat == FAV_CAT) { categoryPicked = false; pcat = FAV_CAT } }
                        item { CategoryCard("⟲ Son 10 Kanal (${recent10.size})", pcat == RECENT_CAT) { categoryPicked = false; pcat = RECENT_CAT } }
                        item { CategoryCard("Tüm Kanallar (${base.size})", pcat.isBlank()) { categoryPicked = false; pcat = "" } }
                        item { SmallCard("⌂ Ana Sayfa", false) { (ctx as? PlayerActivity)?.exitByUser() } }
                        itemsIndexed(visibleCats, key = { _, c -> c.id }) { _, c -> CategoryCard("${c.name} (${cCnt[c.id] ?: 0})", pcat == c.id) { categoryPicked = true; pcat = c.id } }
                    }
                }
                Column(Modifier.width(if (BuildConfig.PHONE) 282.dp else 400.dp)) {
                    Text("Kanallar ($(list.size))  ·  $catName", color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                    if (curCh != null) FocusCard({ Prefs.toggleFavItem(ctx, curCh); favVer++ }, Modifier.fillMaxWidth(), null, RoundedCornerShape(6.dp)) {
                        Text((if (curFav) "★ Favoriden çıkar" else "☆ Bu kanalı favoriye ekle") + "  ·  ${curCh.name}", color = Color(0xFFFFD54F), fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    }
                    LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(3.dp),
                        // listede son kanaldayken aşağı basınca odak kategorilere kaçmaz, kanal değişir
                        modifier = Modifier.onGloballyPositioned { channelCoords = it }.onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown) {
                                val kc = e.nativeKeyEvent.keyCode
                                if (kc == android.view.KeyEvent.KEYCODE_DPAD_DOWN && lastFocusI >= list.size - 1) true else false
                            } else false
                        }) {
                        itemsIndexed(list, key = { i, it -> "${pcat}-${it.id}-$i" }) { i, ch ->
                            val isCur = ch.id == curId
                            var fv by remember(ch.id, favVer) { mutableStateOf("LIVE-${ch.id}" in favIds) }
                            // kanal üstünde OK'yi basılı tutunca (yanıp sönmeden) seçenek menüsü açılır
                            val holdMod = Modifier.fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) { ui.overlayFocus = ch; lastFocusI = i } }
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
            Text("OK: izle   Basılı tut: seçenekler   ◄: kategoriler   Numara yaz: kanala atla   CH+/CH-: kanal   Geri: kapat", color = Color.LightGray,
                fontSize = 12.sp, maxLines = 1, modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 6.dp).background(Color(0x99000000)).padding(6.dp))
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
            if (!hasEmbedded && allSubs.isEmpty()) MenuOption("Bu yayında altyazı yok", "Film/dizinin dosyasında gömülü altyazı ya da harici altyazı bulunamadı.", true) { }
            if (hasEmbedded) MenuOption("Gömülü altyazı (filmin içinde)", "Dili: " + langName(embeddedTracks(tracks, androidx.media3.common.C.TRACK_TYPE_TEXT).firstOrNull()?.first), subSel == -2) { subSel = -2; close() }
            allSubs.forEachIndexed { i, pair ->
                val lang = subtitleUrls.firstOrNull { it.second == pair.first }?.first ?: "tr"
                MenuOption(langName(lang).ifBlank { lang } + " altyazı" + (if (i >= subFiles.size) " (internet)" else ""), lang, subSel == i) { subSel = i; close() }
            }
            // ---- internetten Türkçe altyazı ara ----
            val subName = remember(ui.curItem) { (if (title.isNotBlank()) title else ui.curItem?.name ?: "") }
            MenuOption(if (subSearching) "Aranıyor…" else "⟳ Türkçe altyazı ara (internet)", if (Prefs.subApiKey(ctx).isBlank()) "Önce Ayarlar → Altyazı API anahtarı girin" else (SubSearch.titleOf(subName).first + " için aranır"),
                false) {
                if (!subSearching && Prefs.subApiKey(ctx).isNotBlank()) subScope.launch {
                    subSearching = true; subErr = ""; subHits = emptyList()
                    runCatching { SubSearch.search(ctx, subName) }.onSuccess { subHits = it; if (it.isEmpty()) subErr = "Türkçe altyazı bulunamadı" }
                        .onFailure { subErr = "Arama başarısız: " + (it.message ?: "") }
                    subSearching = false
                }
            }
            subHits.take(6).forEach { h ->
                MenuOption("İndir: " + h.title.take(38), "Türkçe", false) {
                    subScope.launch {
                        subSearching = true
                        val f = SubSearch.download(ctx, h.link, h.title)
                        subSearching = false
                        if (f != null) { webSubs.add("tr" to f); subSel = subFiles.size + webSubs.size - 1; close() }
                        else subErr = "Altyazı indirilemedi (dosya .zip olabilir)"
                    }
                }
            }
            if (subErr.isNotBlank()) Text(subErr, color = Accent, fontSize = 13.sp)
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

/** Oynatıcı alt şeridi için küçük buton. */
@Composable
private fun SmallBtn(text: String, onClick: () -> Unit, requester: FocusRequester? = null, act0: () -> Unit = {}) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    // odakta bulunan buton parlak camgöbeği ile belirgin görünür
    Box((if (requester != null) Modifier.focusRequester(requester) else Modifier).graphicsLayer { scaleX = if (f) 1.08f else 1f; scaleY = if (f) 1.08f else 1f }.clip(shape)
        .background(if (f) Cyan else Color(0x40FFFFFF)).border(3.dp, if (f) Color.White else Color.Transparent, shape)
        .onFocusChanged { f = it.isFocused; if (it.isFocused) { act0(); PlayAct.hit() } }.onKeyEvent { act0(); PlayAct.hit(); false }.clickable { act0(); PlayAct.hit(); onClick() }.padding(horizontal = 13.dp, vertical = 9.dp)) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = if (f) Color.Black else Color.White)
    }
}

@Composable
private fun SmallCard(text: String, on: Boolean, onClick: () -> Unit) {
    FocusCard(onClick, Modifier.fillMaxWidth(), null, RoundedCornerShape(6.dp)) {
        Text(text, color = if (on) Cyan else Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp))
    }
}

/** Category stays visibly selected while DPAD focus moves to the channel list. */
@Composable
private fun CategoryCard(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    FocusCard(onClick, Modifier.fillMaxWidth(), null, shape) {
        Text(text, color = if (selected) Color.White else Color.White, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Medium, maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(shape)
                .background(if (selected) Cyan.copy(alpha = 0.34f) else Color.Transparent)
                .border(if (selected) 2.dp else 0.dp, if (selected) Cyan else Color.Transparent, shape)
                .padding(horizontal = 8.dp, vertical = 9.dp))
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
    val ime = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { first.requestFocus() }; runCatching { ime?.hide() } }
    if (!open) return
    val doClose: () -> Unit = { open = false; onClose() }
    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
    val swallow = Modifier.onKeyEvent { android.os.SystemClock.uptimeMillis() - openedAt < swallowMs }
    // ayrı pencere yerine oynatıcı ekranının üstünde gösterilir (telefonda ekran kayması/küçülme olmaz)
    BackHandler { doClose() }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {},
        contentAlignment = Alignment.Center) {
        androidx.compose.material3.Surface(color = BgDark, shape = RoundedCornerShape(18.dp), modifier = swallow) {
            Column(Modifier.padding(22.dp).widthIn(min = if (BuildConfig.PHONE) 260.dp else 380.dp, max = 460.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

object PlayAct {
    var tick by mutableIntStateOf(0)
        private set
    fun hit() { tick++ }
}
