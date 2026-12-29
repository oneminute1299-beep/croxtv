package com.engplayer.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

object Cache {
    val data = HashMap<String, Any>()
}

object Repo {
    suspend fun categories(p: Playlist, kind: StreamKind): List<Category> {
        val key = "cat:${p.id}:${kind.name}"
        (Cache.data[key] as? List<Category>)?.let { return it }
        val list = if (p.type == SourceType.M3U) {
            all(p, kind).map { it.categoryId }.distinct().sorted()
                .map { Category(it, it.ifBlank { "Genel" }) }
        } else XtreamClient(p).categories(kind)
        Cache.data[key] = list
        return list
    }

    suspend fun all(p: Playlist, kind: StreamKind): List<StreamItem> {
        val key = "all:${p.id}:${kind.name}"
        (Cache.data[key] as? List<StreamItem>)?.let { return it }
        val list = if (p.type == SourceType.M3U) M3U.load(p.m3uUrl) else XtreamClient(p).streams(kind)
        Cache.data[key] = list
        return list
    }

    suspend fun m3uByKind(p: Playlist, kind: StreamKind): List<StreamItem> =
        all(p, StreamKind.LIVE).filter { it.kind == kind }

    suspend fun seriesInfo(p: Playlist, s: StreamItem): List<Season> =
        if (p.type == SourceType.M3U) emptyList() else XtreamClient(p).seriesInfo(s.id)

    suspend fun epg(p: Playlist, s: StreamItem): List<EpgEntry> =
        if (p.type == SourceType.M3U) emptyList() else XtreamClient(p).shortEpg(s.id)

    fun clear() = Cache.data.clear()
}

object BrandingLoader {
    /** Fetch branding at startup; invalid responses never replace the last valid cache. */
    suspend fun load(ctx: Context): Branding {
        val local = Prefs.branding(ctx)
        val url = BuildConfig.BRANDING_URL
        if (url.isBlank()) return local ?: Branding()
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).build()
                val text = XtreamClient.http.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) throw Exception("Branding HTTP ${response.code}")
                    response.body?.string() ?: throw Exception("Empty branding response")
                }
                val branding = brandingFromJson(text)
                Prefs.setBranding(ctx, branding)
                branding
            }.getOrNull() ?: local ?: Branding()
        }
    }
}
