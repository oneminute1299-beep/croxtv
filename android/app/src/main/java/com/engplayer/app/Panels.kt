package com.engplayer.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * "Tüm Paneller (Birleşik)" modu: cihazdaki tüm hesapların canlı / film / dizileri tek listede gösterilir.
 * Birleşik öğelerin categoryId'si "PK|<panelAnahtarı>|<özgün kategori>" biçimindedir; oynatılırken
 * hangi panelden geldiği buradan bulunur.
 */
object Panels {
    private const val TAG = "PK|"
    @Volatile var map: Map<String, Playlist> = emptyMap()

    fun key(p: Playlist): String =
        if (p.type == SourceType.M3U) "m|" + p.m3uUrl.hashCode().toString()
        else "x|" + p.server.trim().trimEnd('/').lowercase() + "|" + p.username.lowercase()

    fun shortName(p: Playlist): String {
        val n = p.name.trim()
        if (n.isNotBlank()) return n
        if (p.type == SourceType.M3U) return "Kendi listem"
        return p.server.removePrefix("http://").removePrefix("https://").substringBefore(":").substringBefore(".").replaceFirstChar { it.uppercase() }
    }

    /** Cihazdaki aktif hesapları oynatılabilir listelere çevirir. */
    fun playlistsOf(ctx: Context): List<Playlist> {
        val out = mutableListOf<Playlist>()
        Prefs.accounts(ctx).filter { it.status == "active" }.forEachIndexed { i, a ->
            val p = when {
                a.type == "xtream" && a.server.isNotBlank() && a.username.isNotBlank() ->
                    Playlist(i + 100L, a.name.ifBlank { a.username }, SourceType.XTREAM, a.server, a.username, a.password)
                a.url.contains("get.php") -> UrlBuilder.xtreamFromLink(a.url)?.let { (s, u, pw) ->
                    Playlist(i + 100L, a.name.ifBlank { u }, SourceType.XTREAM, s, u, pw) }
                a.url.isNotBlank() -> Playlist(i + 100L, a.name.ifBlank { "Liste ${i + 1}" }, SourceType.M3U, m3uUrl = a.url)
                else -> null
            }
            if (p != null) out.add(p)
        }
        map = out.associateBy { key(it) }
        return out
    }

    fun tagItem(p: Playlist, it: StreamItem): StreamItem {
        val k = key(p)
        val cat = if (it.categoryId.startsWith(TAG)) it.categoryId else "$TAG$k|${it.categoryId}"
        val url = it.url.ifBlank {
            runCatching { if (it.kind == StreamKind.LIVE) UrlBuilder.live(p, it) else UrlBuilder.movie(p, it) }.getOrDefault("")
        }
        return it.copy(categoryId = cat, url = url)
    }

    fun tagCat(p: Playlist, c: Category) = Category("$TAG${key(p)}|${c.id}", "${shortName(p)} · ${c.name}")

    /** Öğenin geldiği panelin anahtarı (birleşik değilse boş). */
    fun ownerKey(item: StreamItem): String =
        if (item.categoryId.startsWith(TAG)) item.categoryId.removePrefix(TAG).substringBefore('|') else ""

    fun ownerName(item: StreamItem): String = ownerKey(item).let { k -> if (k.isBlank()) "" else map[k]?.let { shortName(it) } ?: k }

    fun untag(catId: String): String = if (catId.startsWith(TAG)) catId.substringAfter("|").substringAfter("|") else catId

    /** Birleşik öğenin ait olduğu panel; değilse yedek panel. */
    fun resolve(item: StreamItem, fallback: Playlist): Playlist {
        val c = item.categoryId
        if (!c.startsWith(TAG)) return fallback
        val rest = c.removePrefix(TAG)
        val idx = rest.indexOf('|')
        val k = if (idx >= 0) rest.substring(0, idx) else rest
        return map[k] ?: fallback
    }

    private suspend fun itemsOf(p: Playlist, kind: StreamKind): List<StreamItem> =
        if (p.type == SourceType.M3U) Repo.m3uByKind(p, kind) else Repo.all(p, kind)

    /** Birleşik modda film/dizi listesi (önbellekli). */
    suspend fun items(ctx: Context, p: Playlist, kind: StreamKind): List<StreamItem> {
        if (!Prefs.allPanels(ctx)) return itemsOf(p, kind)
        val ck = "PK:items:${kind.name}"
        (Cache.data[ck] as? List<StreamItem>)?.let { return it }
        val list = withContext(Dispatchers.IO) {
            coroutineScope {
                playlistsOf(ctx).map { pl -> async { runCatching { itemsOf(pl, kind).map { tagItem(pl, it) } }.getOrDefault(emptyList()) } }
                    .flatMap { it.await() }
            }
        }
        if (list.isNotEmpty()) Cache.data[ck] = list
        return list
    }

    suspend fun categories(ctx: Context, p: Playlist, kind: StreamKind): List<Category> {
        if (!Prefs.allPanels(ctx)) return Repo.categories(p, kind)
        val ck = "PK:cats:${kind.name}"
        (Cache.data[ck] as? List<Category>)?.let { return it }
        val list = withContext(Dispatchers.IO) {
            coroutineScope {
                playlistsOf(ctx).map { pl -> async { runCatching { Repo.categories(pl, kind).map { tagCat(pl, it) } }.getOrDefault(emptyList()) } }
                    .flatMap { it.await() }
            }
        }
        if (list.isNotEmpty()) Cache.data[ck] = list
        return list
    }

    /** Birleşik canlı listesi (LiveCache'i doldurur). */
    suspend fun loadLive(ctx: Context, p: Playlist) = withContext(Dispatchers.IO) {
        val (cats, all) = coroutineScope {
            val pls = playlistsOf(ctx)
            val c = async { pls.flatMap { pl -> runCatching { Repo.categories(pl, StreamKind.LIVE).map { tagCat(pl, it) } }.getOrDefault(emptyList()) } }
            val a = async { coroutineScope {
                pls.map { pl -> async { runCatching { itemsOf(pl, StreamKind.LIVE).map { tagItem(pl, it) } }.getOrDefault(emptyList()) } }.flatMap { it.await() }
            } }
            c.await() to a.await()
        }
        LiveCache.cats = cats; LiveCache.all = all; LiveCache.curKey = "ALL"
    }

    fun reset() { map = emptyMap(); Cache.data.keys.filter { it.startsWith("PK:") }.forEach { Cache.data.remove(it) } }
}
