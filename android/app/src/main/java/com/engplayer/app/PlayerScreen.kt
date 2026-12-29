package com.engplayer.app

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
fun PlayerScreen(url: String, title: String, category: String, logo: String, live: Boolean, epg: String, clock: String) {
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
                    if (live || latestRetry.value < 3) {
                        retryCount++
                        retryKey++
                    } else error = "Yayın oynatılamadı. Bağlantınızı veya yayın adresini kontrol edin."
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) error = ""
                }
            })
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(url, retryKey) {
        if (url.isBlank()) { error = "Geçersiz yayın adresi"; return@LaunchedEffect }
        if (retryKey > 0) delay(1500)
        if (retryKey == 0) retryCount = 0
        player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(if (url.contains(".m3u8", true) || url.contains("type=m3u", true)) MimeTypes.APPLICATION_M3U8 else null).build())
        player.prepare()
        player.playWhenReady = true
    }
    BackHandler { (ctx as? PlayerActivity)?.finish() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { c ->
            PlayerView(c).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = true
                controllerAutoShow = true
                controllerShowTimeoutMs = 5000
                controllerHideOnTouch = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            }
        }, update = { it.player = player }, onRelease = { it.player = null }, modifier = Modifier.fillMaxSize())
        if (error.isNotBlank()) Text(error, color = Accent, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center).padding(30.dp))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xB0111317)).padding(horizontal = 28.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (category.isNotBlank()) Text(category, color = Cyan, fontSize = 14.sp)
                    if (live) Text(if (epg.isBlank()) "Şimdi: Program bilgisi yükleniyor..." else "Şimdi: $epg", color = Color.LightGray, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(clock, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp))
            }
        }
    }
}
