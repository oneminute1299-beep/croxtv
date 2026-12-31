package com.engplayer.app

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/** Önizleme <-> tam ekran geçişinde aynı oynatıcı taşınır: yeniden bağlanma/kararma olmaz. */
object PlayerHandoff {
    @Volatile private var holder: androidx.media3.exoplayer.ExoPlayer? = null
    @Volatile private var claimed: androidx.media3.exoplayer.ExoPlayer? = null

    /** Tam ekran oynatıcıyı devraldı mı (önizleme onu duraklatmamalı). */
    fun isClaimed(p: androidx.media3.exoplayer.ExoPlayer?) = p != null && claimed === p

    fun mediaId(p: androidx.media3.common.Player?) = runCatching { p?.currentMediaItem?.mediaId }.getOrNull()

    /** Aynı yayın için hazır oynatıcı varsa alınır (sahipliği devralınır). */
    fun take(url: String): androidx.media3.exoplayer.ExoPlayer? {
        val p = holder ?: return null
        if (url.isBlank() || mediaId(p) != url || p.playerError != null) return null
        holder = null; claimed = p
        runCatching { p.videoScalingMode = androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT }
        return p
    }

    /** 5 sn içinde kimse almazsa kapatılır. */
    fun give(p: androidx.media3.exoplayer.ExoPlayer?) {
        if (p == null) return
        if (claimed === p) return // başka ekran devraldı, dokunma
        val old = holder; holder = p
        if (old != null && old !== p && claimed !== old) runCatching { old.release() }
        kotlinx.coroutines.GlobalScope.launch {
            kotlinx.coroutines.delay(2500)
            if (holder === p && claimed !== p) { holder = null; runCatching { p.pause(); p.release() } }
        }
    }
}
