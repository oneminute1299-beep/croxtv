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
/** Telefonda son yüklenen listeler cihazda saklanır: açılışta anında görünür, arka planda yenilenir. */
object DiskCache {
    private fun f(ctx: Context, k: String) = java.io.File(ctx.filesDir, "cache_" + k.replace(Regex("[^A-Za-z0-9]"), "_") + ".json")

    fun loadItems(ctx: Context, k: String): List<StreamItem>? = runCatching {
        val a = org.json.JSONArray(f(ctx, k).readText().trim().ifEmpty { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            StreamItem(o.getLong("id"), o.getString("n"), o.optString("i"), o.optString("c"), o.optString("e"),
                runCatching { StreamKind.valueOf(o.getString("k")) }.getOrDefault(StreamKind.MOVIE), o.optString("u"), o.optString("r"))
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun saveItems(ctx: Context, k: String, l: List<StreamItem>) = runCatching {
        val a = org.json.JSONArray()
        l.forEach { a.put(org.json.JSONObject().put("id", it.id).put("n", it.name).put("i", it.icon).put("c", it.categoryId)
            .put("e", it.ext).put("k", it.kind.name).put("u", it.url).put("r", it.rating)) }
        kotlin.concurrent.thread { runCatching { f(ctx, k).writeText(a.toString()) } }
    }

    fun loadCats(ctx: Context, k: String): List<Category>? = runCatching {
        val a = org.json.JSONArray(f(ctx, k).readText().trim().ifEmpty { "[]" })
        (0 until a.length()).map { i -> Category(a.getJSONObject(i).getString("id"), a.getJSONObject(i).getString("n")) }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun saveCats(ctx: Context, k: String, l: List<Category>) = runCatching {
        val a = org.json.JSONArray()
        l.forEach { a.put(org.json.JSONObject().put("id", it.id).put("n", it.name)) }
        kotlin.concurrent.thread { runCatching { f(ctx, k).writeText(a.toString()) } }
    }

    fun clear(ctx: Context) = runCatching { ctx.filesDir.listFiles { fl -> fl.name.startsWith("cache_") }?.forEach { it.delete() } }
}

object Panels {
    private const val TAG = "PK2|"

    /** "PK2|<uzunluk>:<panelKey>|<kategoriId>" -> (panelKey, kategoriId) */
    private fun parseTag(catId: String): Pair<String, String>? {
        if (!catId.startsWith(TAG)) return null
        val rest = catId.substring(TAG.length)
        val c = rest.indexOf(':')
        if (c <= 0) return null
        val n = rest.substring(0, c).toIntOrNull() ?: return null
        if (rest.length < c + 1 + n) return null
        return rest.substring(c + 1, c + 1 + n) to rest.substring(c + 2 + n)
    }
    @Volatile var map: Map<String, Playlist> = emptyMap()

    fun key(p: Playlist): String =
        if (p.type == SourceType.M3U) "m|" + p.m3uUrl.hashCode().toString()
        else "x|" + p.server.trim().trimEnd('/').lowercase() + "|" + p.username.lowercase()

    /** Hesabın panel anahtarı (canlı panel hafızasıyla eşleşir). */
    fun accountKey(a: Activation): String = when {
        a.type.equals("xtream", true) && a.server.isNotBlank() && a.username.isNotBlank() ->
            "x|" + a.server.trim().trimEnd('/').lowercase() + "|" + a.username.lowercase()
        a.url.contains("get.php") -> UrlBuilder.xtreamFromLink(a.url)?.let { "x|" + it.first.trim().trimEnd('/').lowercase() + "|" + it.second.lowercase() }
            ?: ("m|" + a.url.hashCode().toString())
        a.url.isNotBlank() -> "m|" + a.url.hashCode().toString()
        else -> ""
    }

    fun activationFor(ctx: Context, k: String): Activation? =
        if (k.isBlank()) null else Prefs.accounts(ctx).firstOrNull { it.status == "active" && accountKey(it) == k }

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
        val cat = if (it.categoryId.startsWith(TAG)) it.categoryId else "$TAG${k.length}:$k|${it.categoryId}"
        val url = it.url.ifBlank {
            runCatching { if (it.kind == StreamKind.LIVE) UrlBuilder.live(p, it) else UrlBuilder.movie(p, it) }.getOrDefault("")
        }
        return it.copy(categoryId = cat, url = url)
    }

    fun tagCat(p: Playlist, c: Category) = Category("$TAG${key(p).length}:${key(p)}|${c.id}", "${shortName(p)} · ${c.name}")

    /** Öğenin geldiği panelin anahtarı (birleşik değilse boş). */
    fun ownerKey(item: StreamItem): String =
        parseTag(item.categoryId)?.first ?: ""

    fun ownerName(item: StreamItem): String = ownerKey(item).let { k -> if (k.isBlank()) "" else map[k]?.let { shortName(it) } ?: k }

    fun ownerKeyCat(catId: String): String = parseTag(catId)?.first ?: ""

    /** Kategori id'sinin geldiği panelin kısa adı (birleşik değilse boş). */
    fun ownerShortCat(catId: String): String = parseTag(catId)?.first?.let { k -> map[k]?.let { shortName(it) } } ?: ""

    fun untag(catId: String): String = parseTag(catId)?.second ?: catId

    /** Birleşik öğenin ait olduğu panel; değilse yedek panel. */
    fun resolve(item: StreamItem, fallback: Playlist): Playlist {
        val k = parseTag(item.categoryId)?.first ?: return fallback
        return map[k] ?: fallback
    }

    private suspend fun itemsOf(p: Playlist, kind: StreamKind): List<StreamItem> =
        if (p.type == SourceType.M3U) Repo.m3uByKind(p, kind) else Repo.all(p, kind)

    /** Birleşik modda film/dizi listesi (önbellekli). */
    suspend fun items(ctx: Context, p: Playlist, kind: StreamKind): List<StreamItem> = Prefs.chanFilter(ctx, rawItems(ctx, p, kind))
    suspend fun rawItems(ctx: Context, p: Playlist, kind: StreamKind): List<StreamItem> {
        val ck = "PK2:items:${kind.name}"
        if (!Prefs.allPanels(ctx)) {
            val sk = "$ck:${(p.server + "_" + p.username).replace(Regex("[^A-Za-z0-9]"), "_").take(40)}"
            (Cache.data[sk] as? List<StreamItem>)?.let { return it }
            DiskCache.loadItems(ctx, sk)?.let { Cache.data[sk] = it; return it }
            val one = itemsOf(p, kind)
            if (one.isNotEmpty()) { Cache.data[sk] = one; DiskCache.saveItems(ctx, sk, one) }
            return one
        }
        (Cache.data[ck] as? List<StreamItem>)?.let { return it }
        DiskCache.loadItems(ctx, ck)?.let { Cache.data[ck] = it; return it }
        val list = withContext(Dispatchers.IO) {
            coroutineScope {
                playlistsOf(ctx).map { pl -> async { runCatching { itemsOf(pl, kind).map { tagItem(pl, it) } }.getOrDefault(emptyList()) } }
                    .flatMap { it.await() }
            }
        }
        if (list.isNotEmpty()) { Cache.data[ck] = list; DiskCache.saveItems(ctx, ck, list) }
        return list
    }

    suspend fun categories(ctx: Context, p: Playlist, kind: StreamKind): List<Category> {
        val ck = "PK2:cats:${kind.name}"
        if (!Prefs.allPanels(ctx)) {
            val sk = "$ck:${(p.server + "_" + p.username).replace(Regex("[^A-Za-z0-9]"), "_").take(40)}"
            (Cache.data[sk] as? List<Category>)?.let { return it }
            DiskCache.loadCats(ctx, sk)?.let { Cache.data[sk] = it; return it }
            val one = Repo.categories(p, kind)
            if (one.isNotEmpty()) { Cache.data[sk] = one; DiskCache.saveCats(ctx, sk, one) }
            return one
        }
        (Cache.data[ck] as? List<Category>)?.let { return it }
        DiskCache.loadCats(ctx, ck)?.let { Cache.data[ck] = it; return it }
        val list = withContext(Dispatchers.IO) {
            coroutineScope {
                playlistsOf(ctx).map { pl -> async { runCatching { Repo.categories(pl, kind).map { tagCat(pl, it) } }.getOrDefault(emptyList()) } }
                    .flatMap { it.await() }
            }
        }
        if (list.isNotEmpty()) { Cache.data[ck] = list; DiskCache.saveCats(ctx, ck, list) }
        return list
    }

    /** Birleşik canlı listesi (LiveCache'i doldurur). */
    suspend fun loadLive(ctx: Context, p: Playlist) = withContext(Dispatchers.IO) {
        val pls = playlistsOf(ctx)
        val errs = java.util.Collections.synchronizedList(mutableListOf<String>())
        val (cats, all) = coroutineScope {
            val c = async { pls.flatMap { pl -> runCatching { Repo.categories(pl, StreamKind.LIVE).map { tagCat(pl, it) } }
                .onFailure { errs += pl.name + ": " + (it.message ?: "hata") }.getOrDefault(emptyList()) } }
            val a = async { coroutineScope {
                pls.map { pl -> async { runCatching { itemsOf(pl, StreamKind.LIVE).map { tagItem(pl, it) } }
                    .onFailure { errs += pl.name + ": " + (it.message ?: "hata") }.getOrDefault(emptyList()) } }.flatMap { it.await() }
            } }
            c.await() to a.await()
        }
        LiveCache.err = errs.joinToString("\n").take(300)
        LiveCache.cats = cats; LiveCache.all = all; LiveCache.curKey = "ALL"
        // sonraki açılışta beklemeden gösterilsin
        if (all.isNotEmpty()) { LiveCache.save(); DiskCache.saveItems(ctx, "PK2:items:LIVE", all); DiskCache.saveCats(ctx, "PK2:cats:LIVE", cats) }
    }

    /** Önbelleği atlayıp birleşik film/dizi listesini ağdan yeniden çeker. */
    fun invalidate(kind: StreamKind) { Cache.data.remove("PK2:items:${kind.name}"); Cache.data.remove("PK2:cats:${kind.name}") }

    fun reset() { map = emptyMap(); Cache.data.keys.filter { it.startsWith("PK:") || it.startsWith("PK2:") }.forEach { Cache.data.remove(it) } }
}
