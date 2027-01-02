package com.engplayer.app

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.PHONE) runCatching { requestedOrientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE.let { android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE } }
        if (!BuildConfig.PHONE) WindowCompat.setDecorFitsSystemWindows(window, false)
        if (!BuildConfig.PHONE) WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            EngTheme {
                var activation by remember { mutableStateOf(run {
                    // panel adları (afiş, arama, üst panel butonları) hemen görünsün
                    runCatching { Panels.playlistsOf(this@MainActivity) }
                    val cur = Prefs.activation(this@MainActivity)
                        ?: Prefs.accounts(this@MainActivity).firstOrNull { it.status == "active" }
                            ?.also { activatePlaylist(this@MainActivity, it) }
                    // açılışta: Hesaplarım'da en son seçilen hesap → yoksa canlıda kapanırken seçili panel
                    val c0 = this@MainActivity
                    // sıra: Hesaplarım'da seçilen ANA PANEL → en son seçilen hesap → canlıda kapanırken seçili panel
                    val a2 = Panels.activationFor(c0, Prefs.mainPanel(c0))
                        ?: Panels.activationFor(c0, Prefs.bootKey(c0))
                        ?: Panels.activationFor(c0, Prefs.livePanel(c0))
                    if (a2 != null && a2.status == "active") { activatePlaylist(c0, a2); a2 } else cur
                }) }
                var branding by remember { mutableStateOf(Branding()) }
                LaunchedEffect(Unit) { branding = BrandingLoader.load(this@MainActivity) }
                LaunchedEffect(activation) {
                    activation?.takeIf { it.status == "active" }?.let { a ->
                        if (Session.playlist == null || Session.playlist!!.server != a.server || Session.playlist!!.username != a.username) activatePlaylist(this@MainActivity, a)
                    }
                }
                // Açılışta sunucudan güncel giriş bilgisi çekilir: panel URL'si, kod ya da M3U linki
                // yönetim panelinden değişince cihaz bir sonraki açılışta yeni adrese otomatik geçer.
                LaunchedEffect(Unit) {
                    val current = activation ?: Prefs.activation(this@MainActivity) ?: return@LaunchedEffect
                    if (current.status != "active") return@LaunchedEffect
                    runCatching { ActivationApi.check(this@MainActivity, DeviceIdentity.mac(this@MainActivity)) }.onSuccess { fresh ->
                        // cihaz sunucuda kayıtlı değilse (kendi M3U/xtream listesi ya da MAC değişimi)
                        // yerel giriş KORUNUR; her açılışta tekrar giriş istenmez
                        if (fresh.status !in setOf("active", "suspended", "expired", "blocked")) return@onSuccess
                        val changed = fresh.status != current.status || fresh.server != current.server ||
                            fresh.url != current.url || fresh.username != current.username || fresh.password != current.password
                        if (changed) { activatePlaylist(this@MainActivity, fresh); activation = fresh }
                    }
                }
                if (activation?.status in setOf("active", "suspended", "expired")) {
                    key(activation!!.username, activation!!.server, activation!!.url) {
                        if (BuildConfig.PHONE) PhoneRoot(branding, activation!!, onSwitch = { a -> Prefs.setAllPanels(this@MainActivity, false); Panels.reset(); Panels.playlistsOf(this); Panels.playlistsOf(this@MainActivity); Prefs.setLivePanel(this, Panels.accountKey(a)); Prefs.setBootKey(this, Panels.accountKey(a)); DiskCache.clear(this@MainActivity);
                                LiveCache.save(); LiveCache.all = emptyList(); LiveCache.list = emptyList(); LiveCache.cats = emptyList(); LiveCache.index = -1; LiveCache.curKey = ""
                                activatePlaylist(this@MainActivity, a); activation = a },
                            onLogout = { Prefs.removeAccount(this@MainActivity, activation!!); clearAccount(this@MainActivity); DiskCache.clear(this@MainActivity); activation = null },
                            onAddAccount = { clearAccount(this@MainActivity); activation = null })
                        else DashboardScreen(branding, activation!!, onAdded = { a -> Panels.reset(); Panels.playlistsOf(this@MainActivity); Prefs.setLivePanel(this, Panels.accountKey(a));
                                LiveCache.save(); LiveCache.all = emptyList(); LiveCache.list = emptyList(); LiveCache.cats = emptyList(); LiveCache.index = -1; LiveCache.curKey = ""
                                activatePlaylist(this@MainActivity, a); activation = a }, onLogout = {
                            clearAccount(this@MainActivity)
                            activation = null
                        }, onExit = { finishAffinity() }, onAddAccount = {
                        clearAccount(this@MainActivity)
                        activation = null
                    }, onSwitch = { a -> Panels.reset(); Panels.playlistsOf(this@MainActivity); Prefs.setLivePanel(this, Panels.accountKey(a)); Prefs.setBootKey(this, Panels.accountKey(a));
                            LiveCache.save()
                            LiveCache.all = emptyList(); LiveCache.list = emptyList(); LiveCache.cats = emptyList(); LiveCache.index = -1; LiveCache.curKey = ""
                            activatePlaylist(this@MainActivity, a); activation = a
                        })
                    }
                } else {
                    ActivationScreen(branding, { activation = Prefs.activation(this@MainActivity) },
                        { finishAffinity() },
                        { branding = BrandingLoader.load(this@MainActivity) },
                        { clearAccount(this@MainActivity); activation = null })
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onStart() {
        super.onStart()
        // Arka plan oynatma açıkken uygulamaya geri girildi: kaldığı kanalı aç.
        if (PlayerActivity.active.isNotEmpty()) return
        if (Prefs.resumeLast(this) && Session.playlist != null) {
            Prefs.setResumeLast(this, false)
            val list = LiveCache.list.ifEmpty { LiveCache.all }
            val i = LiveCache.index.coerceIn(0, (list.size - 1).coerceAtLeast(0))
            if (list.isNotEmpty()) { LiveCache.list = list; LiveCache.index = i; playItem(this, Session.playlist!!, list[i], list) }
        }
    }
}

class PlayerActivity : ComponentActivity() {
    private val ui = PlayerUi()
    private lateinit var resumeItem: StreamItem
    companion object { val active = java.util.Collections.synchronizedSet(mutableSetOf<PlayerActivity>()) }

    /** Yeni bir yayın açılırken eski oynatıcı tamamen kapatılır (arka planda çift ses/oynatma olmasın). */
    fun stopHard() {
        releaseNow()
        Prefs.setResumeLast(this, false)
        ui.showControls = false; ui.overlay = false; ui.quickPanel = false
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val others = active.toList()
        active.add(this)
        others.forEach { runCatching { it.stopHard() } }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (BuildConfig.PHONE) { runCatching { requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
            WindowInsetsControllerCompat(window, window.decorView).apply { hide(WindowInsetsCompat.Type.systemBars()); systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE } }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideBars()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finish() }
        })
        val live = intent.getBooleanExtra("live", false)
        val streamId = intent.getLongExtra("streamId", 0L)
        val xtream = intent.getBooleanExtra("xtream", false)
        resumeItem = if (intent.hasExtra("epKindId"))
            StreamItem(intent.getLongExtra("epKindId", 0L), intent.getStringExtra("epName") ?: "", intent.getStringExtra("epIcon") ?: "", "ep", "", StreamKind.MOVIE)
        else StreamItem(intent.getLongExtra("streamItemId", 0L), intent.getStringExtra("title") ?: "", kind = intent.getStringExtra("kind")?.let { StreamKind.valueOf(it) } ?: StreamKind.MOVIE)
        val server = intent.getStringExtra("epgServer") ?: ""
        val user = intent.getStringExtra("epgUser") ?: ""
        val pass = intent.getStringExtra("epgPass") ?: ""
        // canlıda girişte yalnız bilgi çubuğu; alt butonlar ◄ ile açılır
        // panel haritası: çoklu panelde arama sonucu kendi panelinden açılsın
        runCatching { Panels.playlistsOf(this) }
        if (live) { ui.channels = LiveCache.list; ui.curIndex = LiveCache.index; ui.infoOnly = true }
        // film/dizide girişte ince ilerleme çubuğu 3 sn görünür; sonra yalnız OK/▼ ile açılır
        else { ui.infoOnly = true; ui.showControls = true }
        runCatching {
            val kind = intent.getStringExtra("kind")?.let { StreamKind.valueOf(it) } ?: if (live) StreamKind.LIVE else StreamKind.MOVIE
            val item = StreamItem(intent.getLongExtra("streamItemId", 0L), intent.getStringExtra("title") ?: "", intent.getStringExtra("icon") ?: "",
                intent.getStringExtra("category") ?: "", "", kind, url = intent.getStringExtra("url") ?: "")
            if (item.name.isNotBlank()) Prefs.addHistory(this, item, item.url)
            ui.curItem = item
        }
        setContent {
            EngTheme {
                val pinItem = resumeItem
                var locked by remember { mutableStateOf(ParentalLock.isLocked(pinItem)) }
                Box(Modifier.fillMaxSize()) {
                if (locked) PinGate(correct = { Prefs.pin(applicationContext) }, onOk = { ParentalLock.unlock(); locked = false }, onCancel = { finish() })

                LaunchedEffect(locked) { while (locked) { ui.player?.pause(); kotlinx.coroutines.delay(400) } }
                var now by remember { mutableStateOf(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())) }
                var epg by remember { mutableStateOf("") }
                var subtitles by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
                var error by remember { mutableStateOf("") }
                var extraTitle by remember { mutableStateOf(intent.getStringExtra("title") ?: "Yayın") }
                // bölüm uzantısı farklıysa (mp4/m3u8/mkv…) sırayla yedek adresler denenir
                val altUrls = listOf("url", "urlA", "urlB", "urlC").mapNotNull { intent.getStringExtra(it)?.takeIf { u -> u.isNotBlank() } }.distinct()
                var altIdx by remember { mutableIntStateOf(0) }
                var extraUrl by remember { mutableStateOf(altUrls.firstOrNull() ?: "") }
                var extraLogo by remember { mutableStateOf(intent.getStringExtra("logo") ?: "") }
                var extraStream by remember { mutableLongStateOf(streamId) }
                val category = intent.getStringExtra("category") ?: ""
                LaunchedEffect(Unit) {
                    while (true) { now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()); delay(30000) }
                }
                val p = remember { Playlist(1, "", if (xtream) SourceType.XTREAM else SourceType.M3U, server, user, pass) }
                // kanal değişince (CH+ / CH-) yayını ve EPG'yi yenile
                LaunchedEffect(ui.curIndex, ui.curSeq) {
                    val ch = ui.channels.getOrNull(ui.curIndex) ?: return@LaunchedEffect
                    extraTitle = ch.name; extraLogo = ch.icon; extraStream = ch.id
                    ui.curItem = ch.copy(url = ch.url.ifBlank { UrlBuilder.live(p, ch) })
                    extraUrl = ch.url.ifBlank { UrlBuilder.live(p, ch) }
                    // her izlenen kanal "Son 10 Kanal" için kaydedilir
                    if (ch.id != 0L) {
                        ui.recent.removeAll { it.id == ch.id }; ui.recent.add(0, ch)
                        if (ui.recent.size > 20) while (ui.recent.size > 20) ui.recent.removeAt(ui.recent.size - 1)
                        runCatching { Prefs.addHistory(this@PlayerActivity, ch.copy(url = extraUrl), extraUrl) }
                    }
                }
                LaunchedEffect(live, extraStream) {
                    if (live && xtream && extraStream != 0L) {
                        val s = StreamItem(extraStream, extraTitle, kind = StreamKind.LIVE)
                        runCatching { Repo.epg(p, s) }.onSuccess { entries -> epg = entries.firstOrNull()?.title.orEmpty() }
                    }
                }
                // film/dizi altyazıları
                LaunchedEffect(Unit) {
                    if (!live && xtream && streamId != 0L) runCatching {
                        XtreamClient(p).subtitles(streamId)
                    }.onSuccess { subtitles = it }
                }
                LaunchedEffect(Unit) {
                    // kaldığı yerden devam
                    val start = intent.getLongExtra("startMs", 0L).takeIf { it > 0 } ?: Prefs.resumePos(this@PlayerActivity, resumeItem)
                    if (live || start <= 0) { ui.resumed = true; return@LaunchedEffect }
                    var waited = 0
                    while (ui.player?.playbackState != Player.STATE_READY && waited < 60000) { kotlinx.coroutines.delay(300); waited += 300 }
                    ui.player?.seekTo(start)
                    ui.resumed = true
                }
                LaunchedEffect(Unit) {
                    // pozisyonu her 5 sn'de kaydet (film/dizi)
                    if (!live) while (true) {
                        kotlinx.coroutines.delay(5000)
                        val pl = ui.player ?: continue
                        if (pl.playbackState == Player.STATE_ENDED) Prefs.clearResumePos(this@PlayerActivity, resumeItem)
                        else if (ui.resumed && pl.playbackState != Player.STATE_BUFFERING) Prefs.setResumePos(this@PlayerActivity, resumeItem, pl.currentPosition)
                    }
                }
                PlayerScreen(ui, extraUrl, extraTitle, category, extraLogo, live, epg, now,
                    // listeden kanal seçilince liste kapanır, yalnız sol üstte kanal adı görünür
                    onPickChannel = { i -> ui.channels = LiveCache.list; LiveCache.index = i; ui.curIndex = i; ui.curSeq++; ui.showControls = false; ui.infoOnly = false
                        if (intent.getBooleanExtra("live", false)) LiveCache.list.getOrNull(i)?.let { LastPreview.id = it.id } },
                    onPickItem = { ch -> pickItem(ch) },
                    onExternal = { ch -> runCatching {
                        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(android.net.Uri.parse(ch.url.ifBlank { UrlBuilder.live(p, ch) }), "video/*")
                            .putExtra("title", ch.name).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } },
                    subtitleUrls = subtitles,
                    onGiveUp = {
                        if (altIdx + 1 < altUrls.size) { altIdx++; error = ""; extraUrl = altUrls[altIdx] }
                        else error = "Yayın oynatılamadı. Bağlantınızı veya yayın adresini kontrol edin."
                    })
            
                }
}
        }
    }

    private var numJob: kotlinx.coroutines.Job? = null
    private val numScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (ui.showControls) ui.lastAct++
        val live = intent.getBooleanExtra("live", false)
        // canlıda kumandanın rakam tuşları: numara yaz → o kategorideki o numaralı kanal açılır
        if (live && event?.repeatCount == 0) {
            val d = when {
                keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
                keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
                else -> -1
            }
            if (d >= 0) {
                ui.numIndicator = (ui.numIndicator + d).take(4)
                numJob?.cancel()
                numJob = numScope.launch {
                    kotlinx.coroutines.delay(1300)
                    val n = ui.numIndicator.toIntOrNull() ?: 0
                    ui.numIndicator = ""
                    val list = LiveCache.list
                    val idx = n - 1
                    if (idx in list.indices) {
                        ui.channels = list; ui.curIndex = idx; LiveCache.index = idx; ui.curSeq++
                        ui.overlay = false; ui.infoOnly = true; ui.showControls = true
                        LastPreview.id = list[idx].id
                    } else android.widget.Toast.makeText(this@PlayerActivity, "Bu listede $n numaralı kanal yok (${list.size} kanal)", android.widget.Toast.LENGTH_SHORT).show()
                }
                return true
            }
        }
        if (live) {
            when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_BUTTON_R1,
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_F1,
                KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> return channel(1)
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_BUTTON_L1,
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_F2,
                KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> return channel(-1)
            }
        }
        // film/dizi: ilerleme çubuğu odaktayken ◄► Compose'a bırakılır (çubuk 30 sn sarar)
        // çubuk GÖRÜNÜRKEN ve odaktayken ◄► 30 sn sarar; başka durumda 5 sn
        if (!live && ui.barFocused && ui.showControls && ui.infoOnly && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT))
            return super.onKeyDown(keyCode, event)
        when (keyCode) {
            // OK: katmanı aç (kapalıysa). Açıksa odak kanallara gider.
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                // canlıda ORTA (OK): doğrudan kanal listesi, alt butonlar çıkmaz
                if (!ui.overlay && live) { ui.overlay = true; ui.showControls = false; ui.infoOnly = false; ui.quickPanel = false; return true }
                // film/dizi: 1. OK kumandayı açar, 2. OK oynat/durdur yapar ve kumandayı kapatır
                // film/dizi: 1. OK yalnız ince çubuk (odakta, ◄► sarar); 2. OK oynat/durdur
                if (!live && !ui.overlay && !ui.quickPanel && event?.repeatCount == 0) {
                    val p = ui.player ?: return true
                    if (!ui.showControls) { ui.showControls = true; ui.infoOnly = true; ui.lastAct++; return true }
                    if (p.isPlaying) p.pause() else p.play()
                    ui.showControls = false; ui.infoOnly = false
                    android.widget.Toast.makeText(this, if (p.isPlaying) "▶ Oynatılıyor" else "⏸ Duraklatıldı", android.widget.Toast.LENGTH_SHORT).show()
                    return true
                }
                if (!ui.showControls || ui.infoOnly) { ui.showControls = true; ui.infoOnly = false; return true }
            }
            // canlıda ▲▼/bilgi: doğrudan kanal listesi; film/dizide kontrolleri aç
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_INFO ->
                if (live) {
                    if (!ui.overlay) { ui.overlay = true; ui.showControls = false; ui.infoOnly = false; ui.quickPanel = false; return true }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    // film/dizi: 1. ▼ ince çubuk, 2. ▼ alt butonlar
                    if (!ui.showControls || !ui.infoOnly) { ui.showControls = true; ui.infoOnly = true; ui.lastAct++; return true }
                    ui.infoOnly = false; ui.lastAct++; return true
                } else if (!ui.showControls) { return true }
            // film/dizi: ekran kapalıyken ◄► 30 sn sarar, gösterge 5 sn ekranda kalır
            // film/dizi: ekran boşken ◄► 5 sn sarar, gösterge 5 sn ekranda kalır (çubuk odaktayken 1 dk)
            KeyEvent.KEYCODE_DPAD_LEFT -> if ((!ui.showControls || (!live && ui.infoOnly)) && !ui.overlay && !ui.quickPanel) {
                if (live) { ui.showControls = true; ui.infoOnly = false; ui.lastAct++ } else seekStep(-5000)
                return true
            } else if (live && ui.showControls) return true
            // canlıda: ekran boşken ► ile sağda favoriler + son 10 kanal paneli
            // canlıda bilgi çubuğu görünürken de ► ile favoriler + son kanallar paneli açılır
            KeyEvent.KEYCODE_DPAD_RIGHT -> if ((!ui.showControls || ui.infoOnly) && !ui.overlay && !ui.quickPanel) {
                if (live) { ui.quickPanel = true; ui.showControls = false; ui.infoOnly = false } else seekStep(5000)
                return true
            } else if (live && ui.showControls) return true // canlıda alt buton açıkken ◄► butonlar arasında gezinir
            // kumandanın renkli/Y/MENU tuşu: oynayan kanalı favoriye ekler/çıkarır
            KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU ->
                if (live && event?.repeatCount == 0) {
                    // liste açıksa odaklı kanal, kapalıysa oynayan kanal için seçenek menüsü
                    if (ui.overlay) { ui.overlayFocus?.let { ui.channelMenuFor = it }; return true }
                    val ch = ui.channels.getOrNull(ui.curIndex) ?: return false
                    Prefs.toggleFavItem(this, ch)
                    android.widget.Toast.makeText(this, if (Prefs.isFav(this, ch)) "★ Favorilere eklendi: ${ch.name}" else "Favoriden çıkarıldı: ${ch.name}", android.widget.Toast.LENGTH_SHORT).show()
                    return true
                }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { ui.seek(-30000); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { ui.seek(30000); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { val p = ui.player ?: return false; if (p.isPlaying) p.pause() else p.play(); ui.showControls = true; return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Hızlı panelden (favoriler / son kanallar) seçilen kanalı aç. */
    private fun pickItem(ch: StreamItem) {
        var idx = LiveCache.list.indexOfFirst { it.id == ch.id }
        if (idx < 0) { LiveCache.list = LiveCache.list + ch; idx = LiveCache.list.size - 1 }
        ui.overlay = false; ui.infoOnly = true; ui.showControls = true
        ui.channels = LiveCache.list; LiveCache.index = idx; ui.curIndex = idx; ui.curSeq++
    }

    /** Kontroller kapalıyken yan tuş: 5 sn sar, yalnız kısa gösterge çıkar. */
    private fun seekStep(ms: Long) {
        // film/dizi: ekran boşken ◄► yalnız 5 sn sarar + kısa gösterge; çubuk/alt buton gelmez
        // (çubuk yalnız OK veya ▼ ile açılır)
        ui.seek(ms); ui.seekToast = ms; ui.seekToastId++
    }

    private fun channel(step: Int): Boolean {
        if (LiveCache.list.isEmpty()) return false
        // CH+ / CH- yalnızca kanalı atlar; kanal listesi (katman) açılmaz.
        ui.curIndex = LiveCache.step(step)
        ui.channels = LiveCache.list
        LiveCache.index = ui.curIndex
        ui.overlay = false
        // kanal değişince yalnız bilgi çubuğu (kanal adı) 3,5 sn görünür, alt butonlar çıkmaz
        ui.infoOnly = true; ui.curSeq++
        ui.showControls = true
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    /** Bazı TV kumandaları CH+/- tuşunu farklı kodla gönderir (PAGE_UP/DOWN, F1/F2 gibi):
     *  odaklı bileşen tuşu tüketmeden önce yakalanır. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (intent.getBooleanExtra("live", false) && event.action == KeyEvent.ACTION_DOWN && ui.channelMenuFor == null) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_F1, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> return channel(1)
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_F2, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> return channel(-1)
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Telefonda: film/dizi oynarken uygulamadan çıkılınca küçük pencere (mini oynatıcı). */
    private var pipWanted = false

    private fun pipParams() = android.app.PictureInPictureParams.Builder()
        .setAspectRatio(android.util.Rational(16, 9))
        .setSourceRectHint(runCatching { val d = window.decorView; android.graphics.Rect(0, 0, d.width, d.height) }.getOrNull())
        .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(Prefs.backgroundPlay(applicationContext)) }
        .build()

    private fun tryPip() {
        if (!canPip() || isFinishing || isInPictureInPictureMode) return
        val p = ui.player ?: return
        if (!p.isPlaying) return
        pipWanted = true
        runCatching { enterPictureInPictureMode(pipParams()) }.onFailure {
            pipWanted = false
            android.widget.Toast.makeText(this, "Mini oynatıcı açılamadı (telefon ayarlarında Resim içinde resim iznini açın)", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun canPip() = BuildConfig.PHONE && android.os.Build.VERSION.SDK_INT >= 26 && Prefs.backgroundPlay(this)

    override fun onUserLeaveHint() {
        if (!canPip()) return super.onUserLeaveHint()
        val p = ui.player ?: return super.onUserLeaveHint()
        if (p.isPlaying) tryPip()
        super.onUserLeaveHint()
    }

    override fun onStart() {
        super.onStart()
        // Android 12+: eve basınca sistem otomatik küçük pencereye geçirir
        if (canPip() && android.os.Build.VERSION.SDK_INT >= 31) runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onResume() {
        super.onResume()
        if (android.os.Build.VERSION.SDK_INT >= 24 && !isInPictureInPictureMode) pipWanted = false
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, cfg: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPip, cfg)
        ui.isPip = isInPip
        if (isInPip) { ui.showControls = false; ui.infoOnly = false; ui.overlay = false; ui.quickPanel = false }
        if (!isInPip) pipWanted = false
        if (!isInPip) runCatching { requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    }

    override fun onPause() {
        super.onPause()
        if (!intent.getBooleanExtra("live", false)) ui.player?.let { if (ui.resumed && it.playbackState != Player.STATE_BUFFERING) Prefs.setResumePos(this, resumeItem, it.currentPosition) }
        // ana ekrana/başka uygulamaya geçildi: hâlâ oynuyorsa mini pencere (menüler/diyaloglar bunu tetiklemez)
        val screenOff = !(getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        if (!isFinishing && !screenOff) tryPip()
        // arka plan oynatma KAPALI: uygulamadan çıkınca ses beklemeden dursun
        if (!isFinishing && !screenOff && !canPip() && !Prefs.backgroundPlay(this)) ui.player?.pause()
    }

    /** Kullanıcı geri tuşu/ana menüyle çıktı: bir dahaki açılışta kaldığı yayına dönme. */
    fun exitByUser() {
        Prefs.setResumeLast(this, false)
        // film/dizi kaldığı yerden devam edebilsin diye çıkmadan önce konum kaydedilir
        if (!intent.getBooleanExtra("live", false)) ui.player?.let { Prefs.setResumePos(this, resumeItem, it.currentPosition) }
        releaseNow()
        finish()
    }

    /** Oynatıcıyı ve panele açık olan bağlantıları hemen kapat. */
    private fun releaseNow() {
        // MainActivity.onStart may need to relaunch the saved live channel after returning from Home.
        active.remove(this)
        val pl = ui.player ?: return
        ui.player = null
        runCatching { pl.stop(); pl.clearMediaItems(); pl.release() }
    }

    override fun onDestroy() { active.remove(this); releaseNow(); super.onDestroy() }

    // Arka plana alınınca: varsayılan olarak yayın durur ve uygulama kapanır (panelde takılı kalmaz).
    // Ayarlardan "Arka planda oynatmayı sürdür" açıksa yayın devam eder ve geri girince aktif olur.
    override fun onStop() {
        super.onStop()
        if (isFinishing || isChangingConfigurations) return
        val screenOff = !(getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        if (!screenOff && android.os.Build.VERSION.SDK_INT >= 26 && (isInPictureInPictureMode || (pipWanted && canPip()))) {
            Prefs.setResumeLast(this, true)
        } else if (Prefs.backgroundPlay(this)) {
            Prefs.setResumeLast(this, true)
        } else {
            // Background playback kapalıyken yayını durdur ama uygulamaya dönünce aynı kanalı
            // önizleme yerine tam ekran oynatıcıda yeniden aç.
            Prefs.setResumeLast(this, !screenOff)
            ui.player?.pause()
            releaseNow()
            finish()
        }
    }

    private fun hideBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
