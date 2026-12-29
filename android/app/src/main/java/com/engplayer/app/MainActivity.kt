package com.engplayer.app

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            EngTheme {
                var activation by remember { mutableStateOf(Prefs.activation(this@MainActivity)) }
                var branding by remember { mutableStateOf(Branding()) }
                LaunchedEffect(Unit) { branding = BrandingLoader.load(this@MainActivity) }
                LaunchedEffect(activation) {
                    activation?.takeIf { it.status == "active" }?.let { activatePlaylist(this@MainActivity, it) }
                }
                // Açılışta sunucudan güncel giriş bilgisi çekilir: panel URL'si, kod ya da M3U linki
                // yönetim panelinden değişince cihaz bir sonraki açılışta yeni adrese otomatik geçer.
                LaunchedEffect(Unit) {
                    val current = activation ?: Prefs.activation(this@MainActivity) ?: return@LaunchedEffect
                    if (current.status != "active") return@LaunchedEffect
                    runCatching { ActivationApi.check(this@MainActivity, DeviceIdentity.mac(this@MainActivity)) }.onSuccess { fresh ->
                        val changed = fresh.status != current.status || fresh.server != current.server ||
                            fresh.url != current.url || fresh.username != current.username || fresh.password != current.password
                        if (changed) { activatePlaylist(this@MainActivity, fresh); activation = fresh }
                    }
                }
                if (activation?.status in setOf("active", "suspended", "expired")) {
                    DashboardScreen(branding, activation!!, {
                        clearAccount(this@MainActivity)
                        activation = null
                    }, { finishAffinity() })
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
}

class PlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideBars()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finish() }
        })
        val url = intent.getStringExtra("url") ?: ""
        val title = intent.getStringExtra("title") ?: "Yayın"
        val category = intent.getStringExtra("category") ?: ""
        val logo = intent.getStringExtra("logo") ?: ""
        val live = intent.getBooleanExtra("live", false)
        val streamId = intent.getLongExtra("streamId", 0L)
        setContent {
            EngTheme {
                var now by remember { mutableStateOf(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())) }
                var epg by remember { mutableStateOf("") }
                LaunchedEffect(live) {
                    while (true) { now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()); delay(30000) }
                }
                LaunchedEffect(streamId) {
                    if (live && streamId != 0L) {
                        val server = intent.getStringExtra("epgServer") ?: ""
                        val p = Playlist(1, "", SourceType.XTREAM, server,
                            intent.getStringExtra("epgUser") ?: "", intent.getStringExtra("epgPass") ?: "")
                        val s = StreamItem(streamId, title, kind = StreamKind.LIVE)
                        while (true) {
                            runCatching { Repo.epg(p, s) }.onSuccess { entries -> epg = entries.firstOrNull()?.title.orEmpty() }
                            delay(60000)
                        }
                    }
                }
                PlayerScreen(url, title, category, logo, live, epg, now)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }
    private fun hideBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
