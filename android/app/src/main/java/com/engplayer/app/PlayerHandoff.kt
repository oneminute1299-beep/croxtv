package com.engplayer.app

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/** Önizleme <-> tam ekran geçişinde aynı oynatıcı taşınır: yeniden bağlanma/kararma olmaz. */
object PlayerHandoff {
    @Volatile private var holder: androidx.media3.exoplayer.ExoPlayer? = null
    @Volatile private var claimed: androidx.media3.exoplayer.ExoPlayer? = null

    /** Tam ekran oynatıcıyı devraldı mı (önizleme onu duraklatmamalı). */
    /** Bir sonraki ekrana taşınacak oynatıcının yayın adresi (yoksa boş). */
    fun holderUrl(): String = runCatching { mediaId(holder) ?: "" }.getOrDefault("")

    fun isClaimed(p: androidx.media3.exoplayer.ExoPlayer?) = p != null && claimed === p

    fun mediaId(p: androidx.media3.common.Player?) = runCatching { p?.currentMediaItem?.mediaId }.getOrNull()

    @Volatile private var others = java.util.concurrent.CopyOnWriteArrayList<androidx.media3.exoplayer.ExoPlayer>()

    /** Yeni oynatıcı kaydedilir; başka ekranlardaki eski oynatıcılar ANINDA kapatılır (eski yayın arkada çalmasın). */
    fun register(p: androidx.media3.exoplayer.ExoPlayer) {
        others.add(p)
        others.filter { it !== p && it !== claimed && it !== holder }.forEach { o ->
            others.remove(o); runCatching { o.stop(); o.pause(); o.release() }
        }
    }

    fun unregister(p: androidx.media3.exoplayer.ExoPlayer) { others.remove(p) }

    /** Aynı yayın için hazır oynatıcı varsa alınır (sahipliği devralınır). */
    fun take(url: String): androidx.media3.exoplayer.ExoPlayer? {
        val p = holder ?: return null
        holder = null; others.remove(p)
        // başka yayın: bekleyen eski oynatıcı HEMEN kapatılır (çift ses olmasın)
        if (url.isBlank() || mediaId(p) != url || p.playerError != null) {
            if (claimed !== p) { runCatching { p.stop(); p.pause(); p.release() } }
            return null
        }
        holder = null; claimed = p
        runCatching { p.videoScalingMode = androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT }
        return p
    }

    /** 5 sn içinde kimse almazsa kapatılır. */
    fun give(p: androidx.media3.exoplayer.ExoPlayer?) {
        if (p == null) return
        // başka ekran devraldıysa sahipliği bırak: sıradaki ekran almazsa kapatılacak
        if (claimed === p) claimed = null
        // kimse devralmazsa diye ses HEMEN kesilir (başka yayınla çift ses olmasın)
        runCatching { p.volume = 0f; if (claimed !== p) p.pause() }
        val old = holder; holder = p; others.remove(p)
        if (old != null && old !== p && claimed !== old) runCatching { old.release() }
        kotlinx.coroutines.GlobalScope.launch {
            kotlinx.coroutines.delay(2500)
            if (holder === p && claimed !== p) { holder = null; runCatching { p.pause(); p.release() } }
        }
    }
}
