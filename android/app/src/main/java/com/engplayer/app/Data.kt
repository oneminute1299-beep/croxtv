package com.engplayer.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

enum class SourceType { XTREAM, M3U }
enum class StreamKind(val api: String) { LIVE("live"), MOVIE("movie"), SERIES("series") }

data class Playlist(
    val id: Long,
    val name: String,
    val type: SourceType,
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val m3uUrl: String = ""
)

data class Category(val id: String, val name: String)

data class StreamItem(
    val id: Long,
    val name: String,
    val icon: String = "",
    val categoryId: String = "",
    val ext: String = "",
    val kind: StreamKind,
    val url: String = "",
    val rating: String = ""
)

data class Favorite(
    val key: String,
    val playlistId: Long,
    val kind: StreamKind,
    val item: StreamItem
)

data class Episode(val id: Long, val title: String, val season: Int, val ep: Int, val ext: String, val icon: String)
data class Season(val number: Int, val episodes: List<Episode>)

data class EpgEntry(val title: String, val description: String, val start: String, val end: String)

data class Activation(
    val status: String = "pending",
    val name: String = "",
    val type: String = "m3u",
    val url: String = "",
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val expires: String = "",
    val panel: String = "",
    val message: String = ""
)

data class Branding(
    val appName: String = "CROX TV",
    val logoUrl: String = "",
    val backgroundUrl: String = "",
    val server: String = "",
    val m3uUrl: String = "",
    val panelsJson: String = "[]",
    val siteUrl: String = ""
)

data class BrandPanel(val name: String, val server: String)

data class CodeDetails(
    val status: String = "",
    val code: String = "",
    val label: String = "",
    val type: String = "m3u",
    val needsLogin: Boolean = false,
    val panel: String = "",
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val url: String = "",
    val message: String = ""
)

fun CodeDetails.fromJson(text: String): CodeDetails {
    val o = JSONObject(text)
    return CodeDetails(
        status = o.optString("status", "error"),
        code = o.optString("code"),
        label = o.optString("label"),
        type = o.optString("type", "m3u"),
        needsLogin = o.optBoolean("needsLogin", false),
        panel = o.optString("panel"),
        server = o.optString("server"),
        username = o.optString("username"),
        password = o.optString("password"),
        url = o.optString("url", o.optString("m3uUrl", o.optString("m3u_url", ""))),
        message = o.optString("message")
    )
}

fun Branding.panelList(): List<BrandPanel> {
    fun parseArray(array: JSONArray): List<BrandPanel> {
        val result = mutableListOf<BrandPanel>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val server = o.optString("server").trim()
            if (server.isNotBlank()) result += BrandPanel(o.optString("name", server), server)
        }
        return result
    }
    return runCatching {
        val value = JSONTokener(panelsJson).nextValue()
        when (value) {
            is JSONArray -> parseArray(value)
            is JSONObject -> {
                val list = value.optJSONArray("list") ?: value.optJSONArray("panels") ?: value.optJSONArray("items")
                if (list != null) parseArray(list) else {
                    val result = mutableListOf<BrandPanel>()
                    for (key in value.keys()) {
                        val server = value.optString(key).trim()
                        if (server.isNotBlank() && server.startsWith("http")) result += BrandPanel(key, server)
                    }
                    result
                }
            }
            else -> emptyList()
        }
    }.getOrDefault(emptyList())
}

object CroxBrand {
    private val legacyNames = listOf("MYDRE" + "ATV", "MYDREAM" + "TV", "ENG" + "PRIME", "ENG" + "PLAYER")

    fun appName(value: String?): String {
        val name = value?.trim().orEmpty()
        return if (name.isBlank() || legacyNames.any { name.equals(it, ignoreCase = true) }) "CROX TV" else name
    }

    fun assetUrl(value: String?): String {
        val url = value?.trim().orEmpty()
        return when {
            url.isBlank() || url.startsWith("<") -> ""
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> Net.base + url
            else -> url
        }
    }
}

fun brandingFromJson(text: String): Branding {
    val o = JSONObject(text)
    return Branding(
        siteUrl = o.optString("site_url").trimEnd('/'),
        appName = CroxBrand.appName(o.optString("app_name")),
        logoUrl = CroxBrand.assetUrl(o.optString("logo_url")),
        backgroundUrl = CroxBrand.assetUrl(o.optString("background_url")),
        server = o.optString("server"),
        m3uUrl = o.optString("m3u_url"),
        panelsJson = o.opt("panels")?.toString() ?: "[]"
    )
}

object Prefs {
    internal fun p(ctx: Context): android.content.SharedPreferences {
        val prefs = ctx.getSharedPreferences("crox_tv", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("prefs_migrated", false)) {
            val legacy = ctx.getSharedPreferences("eng" + "player", Context.MODE_PRIVATE)
            prefs.edit().also { editor ->
                legacy.all.forEach { (key, value) ->
                    if (value is String) editor.putString(key, value)
                    else if (value is Long) editor.putLong(key, value)
                    else if (value is Int) editor.putInt(key, value)
                    else if (value is Boolean) editor.putBoolean(key, value)
                    else if (value is Float) editor.putFloat(key, value)
                    else if (value is Set<*>) editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
                editor.putBoolean("prefs_migrated", true).apply()
            }
        }
        return prefs
    }

    fun activationFromJson(text: String): Activation {
        val o = JSONObject(text)
        val expiresValue = o.opt("expires")?.toString() ?: ""
        val account = o.optJSONObject("user_info") ?: o.optJSONObject("account") ?: o
        return Activation(
            status = o.optString("status", account.optString("status", "pending")),
            name = account.optString("name", account.optString("username", "")),
            type = o.optString("type", account.optString("type", "m3u")),
            url = o.optString("url", account.optString("m3uUrl", account.optString("m3u_url", ""))),
            server = o.optString("server", account.optString("server", account.optString("xtream_url", ""))),
            username = o.optString("username", account.optString("xtream_username", "")),
            password = o.optString("password", account.optString("xtream_password", "")),
            expires = expiresValue,
            panel = o.optString("panel", account.optString("panel", "")),
            message = o.optString("message", account.optString("message", ""))
        )
    }

    fun activation(ctx: Context): Activation? = p(ctx).getString("activation", null)?.let {
        runCatching { activationFromJson(it) }.getOrNull()
    }
    private fun actJson(a: Activation) = JSONObject().put("status", a.status).put("name", a.name)
        .put("type", a.type).put("url", a.url).put("server", a.server)
        .put("username", a.username).put("password", a.password)
        .put("expires", a.expires).put("panel", a.panel).put("message", a.message)
    fun setActivation(ctx: Context, activation: Activation) {
        p(ctx).edit().putString("activation", actJson(activation).toString()).apply()
        // aktif her hesap "Hesaplarım" listesinde saklanır (kaç hesap olursa olsun)
        if (activation.status == "active") saveAccount(ctx, activation)
    }
    fun clearActivation(ctx: Context) = p(ctx).edit().remove("activation").apply()

    /** Cihazdaki kayıtlı hesaplar (DNS, Germany …). */
    fun accounts(ctx: Context): List<Activation> = runCatching {
        val arr = JSONArray(p(ctx).getString("accounts", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { runCatching { activationFromJson(it.toString()) }.getOrNull() } }
    }.getOrDefault(emptyList())
    private fun accountKey(a: Activation) = "${a.type.lowercase()}|${a.server.trimEnd('/').lowercase()}|${a.username}"
    fun saveAccount(ctx: Context, a: Activation) {
        val list = accounts(ctx).filterNot { accountKey(it) == accountKey(a) } + a
        val arr = JSONArray(); list.forEach { arr.put(actJson(it)) }
        p(ctx).edit().putString("accounts", arr.toString()).apply()
    }
    fun removeAccount(ctx: Context, a: Activation) {
        val arr = JSONArray(); accounts(ctx).filterNot { accountKey(it) == accountKey(a) }.forEach { arr.put(actJson(it)) }
        p(ctx).edit().putString("accounts", arr.toString()).apply()
    }
    fun deviceMac(ctx: Context): String? = p(ctx).getString("device_mac", null)
    fun setDeviceMac(ctx: Context, mac: String) = p(ctx).edit().putString("device_mac", mac).apply()
    /** Arka plana alınca yayın sürsün mü (varsayılan: kapalı = uygulama çıkış yapar). */
    fun backgroundPlay(ctx: Context): Boolean = p(ctx).getBoolean("background_play", false)
    fun previewSound(ctx: Context): Boolean = p(ctx).getBoolean("preview_sound", true)
    fun setPreviewSound(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean("preview_sound", on).apply()
    fun setBackgroundPlay(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean("background_play", on).apply()
    /** Arka plan oynatma açıkken geri girince kaldığı yayına dönmek için. */
    fun resumeLast(ctx: Context): Boolean = p(ctx).getBoolean("resume_last", false)
    fun setResumeLast(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean("resume_last", on).apply()
    /** Cihaz tipi: "" sorulmadı, "tv", "tablet", "phone" */
    fun updDismissed(ctx: Context): String = p(ctx).getString("upd_dismissed", "") ?: ""
    fun setUpdDismissed(ctx: Context, v: String) = p(ctx).edit().putString("upd_dismissed", v).apply()
    /** Altyazı arama: "subdl" (varsayılan) veya "os" (OpenSubtitles). */
    fun subProvider(ctx: Context): String = p(ctx).getString("sub_provider", "subdl") ?: "subdl"
    fun setSubProvider(ctx: Context, v: String) = p(ctx).edit().putString("sub_provider", v).apply()
    fun subApiKey(ctx: Context): String = p(ctx).getString("sub_key", "") ?: ""
    fun setSubApiKey(ctx: Context, v: String) = p(ctx).edit().putString("sub_key", v.trim()).apply()
    fun allPanels(ctx: Context): Boolean = p(ctx).getBoolean("all_panels", false)
    /** Canlıda son seçilen panel (açılışta aynı panelde kalır). */
    fun livePanel(ctx: Context): String = p(ctx).getString("livePanel", "") ?: ""
    fun setLivePanel(ctx: Context, k: String) = p(ctx).edit().putString("livePanel", k).apply()
    fun setAllPanels(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean("all_panels", on).apply()
    fun deviceType(ctx: Context): String = p(ctx).getString("device_type", "") ?: ""
    fun setDeviceType(ctx: Context, t: String) = p(ctx).edit().putString("device_type", t).apply()

    /** Favorileri (kanal / film / dizi) tam bilgiyle sakla; Görüntülenim ekranında gösterilir. */
    fun favItems(ctx: Context): List<StreamItem> = runCatching {
        val arr = JSONArray(p(ctx).getString("fav_items", "[]"))
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { o ->
            runCatching { StreamItem(o.getLong("id"), o.optString("name"), o.optString("icon"), o.optString("categoryId"),
                o.optString("ext"), StreamKind.valueOf(o.optString("kind", "LIVE")), url = o.optString("url")) }.getOrNull() } }
    }.getOrDefault(emptyList())
    fun toggleFavItem(ctx: Context, item0: StreamItem) {
        val item = withPanel(item0)
        val key = "${item.kind.name}-${item.id}"
        val ids = favIds(ctx)
        setFavIds(ctx, if (key in ids) ids - key else ids + key)
        val cur = favItems(ctx).filterNot { "${it.kind.name}-${it.id}" == key }
        val add = if (key in ids) emptyList() else listOf(item)
        val next = cur + add
        val arr = JSONArray()
        next.forEach { it -> arr.put(JSONObject().put("id", it.id).put("name", it.name).put("icon", it.icon)
            .put("categoryId", it.categoryId).put("ext", it.ext).put("kind", it.kind.name).put("url", it.url)) }
        p(ctx).edit().putString("fav_items", arr.toString()).apply()
    }
    fun isFav(ctx: Context, item: StreamItem) = "${item.kind.name}-${item.id}" in favIds(ctx)

    /** Film/dizi kaldığı yerden devam: ms cinsinden pozisyon ("kind-id" anahtarıyla). */
    fun resumePos(ctx: Context, item: StreamItem): Long = p(ctx).getLong("pos_${item.kind.name}_${item.id}", 0L)
    fun setResumePos(ctx: Context, item: StreamItem, ms: Long) {
        if (ms < 15000L) p(ctx).edit().remove("pos_${item.kind.name}_${item.id}").apply()
        else p(ctx).edit().putLong("pos_${item.kind.name}_${item.id}", ms).apply()
    }
    fun clearResumePos(ctx: Context, item: StreamItem) = p(ctx).edit().remove("pos_${item.kind.name}_${item.id}").apply()

    fun pin(ctx: Context): String = p(ctx).getString("parental_pin", "1997") ?: "1997"
    fun setPin(ctx: Context, v: String) = p(ctx).edit().putString("parental_pin", v).apply()

    fun playlists(ctx: Context): MutableList<Playlist> {
        val arr = JSONArray(p(ctx).getString("playlists", "[]"))
        val list = mutableListOf<Playlist>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                Playlist(
                    id = o.getLong("id"),
                    name = o.optString("name"),
                    type = if (o.optString("type") == "M3U") SourceType.M3U else SourceType.XTREAM,
                    server = o.optString("server"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    m3uUrl = o.optString("m3uUrl")
                )
            )
        }
        return list
    }

    fun savePlaylists(ctx: Context, list: List<Playlist>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("name", it.name).put("type", it.type.name)
                    .put("server", it.server).put("username", it.username)
                    .put("password", it.password).put("m3uUrl", it.m3uUrl)
            )
        }
        p(ctx).edit().putString("playlists", arr.toString()).apply()
    }

    fun currentId(ctx: Context): Long = p(ctx).getLong("current", -1L)
    fun setCurrentId(ctx: Context, id: Long) = p(ctx).edit().putLong("current", id).apply()

    fun favorites(ctx: Context): MutableList<Favorite> {
        val arr = JSONArray(p(ctx).getString("favorites", "[]"))
        val list = mutableListOf<Favorite>()
        for (i in 0 until arr.length()) {
            try {
                val o = arr.getJSONObject(i)
                val it = o.getJSONObject("item")
                val kind = StreamKind.valueOf(it.getString("kind"))
                list.add(
                    Favorite(
                        key = o.getString("key"),
                        playlistId = o.getLong("playlistId"),
                        kind = kind,
                        item = StreamItem(
                            id = it.getLong("id"), name = it.getString("name"), icon = it.optString("icon"),
                            categoryId = it.optString("categoryId"), ext = it.optString("ext"),
                            kind = kind, url = it.optString("url"), rating = it.optString("rating")
                        )
                    )
                )
            } catch (_: Exception) {
            }
        }
        return list
    }

    fun saveFavorites(ctx: Context, list: List<Favorite>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(
                JSONObject().put("key", f.key).put("playlistId", f.playlistId)
                    .put("item", JSONObject().put("id", f.item.id).put("name", f.item.name)
                        .put("icon", f.item.icon).put("categoryId", f.item.categoryId)
                        .put("ext", f.item.ext).put("kind", f.item.kind.name)
                        .put("url", f.item.url).put("rating", f.item.rating))
            )
        }
        p(ctx).edit().putString("favorites", arr.toString()).apply()
    }

    fun branding(ctx: Context): Branding? {
        val s = p(ctx).getString("branding", null) ?: return null
        return try {
            brandingFromJson(s)
        } catch (_: Exception) {
            null
        }
    }

    /** "Ana panel": ilk açılışta hiçbir seçim yoksa bundan başlanır. */
    fun homeAccount(ctx: Context): String = p(ctx).getString("home_account", "") ?: ""
    fun setHomeAccount(ctx: Context, k: String) = p(ctx).edit().putString("home_account", k).apply()
    /** Hesabın benzersiz imzası (anahtar hesaplamasından bağımsız). */
    fun sig(a: Activation) = listOf(a.type, a.username, a.server, a.url).joinToString("|") { it.trim().trimEnd('/').lowercase() }
    fun homeSig(ctx: Context): String = p(ctx).getString("home_sig", "") ?: ""
    fun setHomeSig(ctx: Context, s: String) = p(ctx).edit().putString("home_sig", s).apply()
    fun lastSig(ctx: Context): String = p(ctx).getString("last_sig", "") ?: ""
    fun setLastSig(ctx: Context, s: String) = p(ctx).edit().putString("last_sig", s).apply()
    /** İmzayla hesabı bul; imza değişmişse kullanıcı adıyla. */
    fun findAct(ctx: Context, s: String): Activation? = if (s.isBlank()) null else runCatching {
        val acts = accounts(ctx)
        val u = s.split("|").getOrNull(1).orEmpty()
        acts.firstOrNull { sig(it) == s } ?: acts.firstOrNull { u.isNotBlank() && it.username.trim().lowercase() == u }
    }.getOrNull()
    fun setFavItemsRaw(ctx: Context, l: List<StreamItem>) = runCatching {
        val arr = JSONArray(); l.forEach { it -> arr.put(JSONObject().put("id", it.id).put("name", it.name).put("icon", it.icon)
            .put("categoryId", it.categoryId).put("ext", it.ext).put("kind", it.kind.name).put("url", it.url)) }
        p(ctx).edit().putString("fav_items", arr.toString()).apply()
    }
    fun setHistoryRaw(ctx: Context, l: List<StreamItem>) = runCatching {
        p(ctx).edit().putString("history", l.joinToString("\n") {
            "${it.kind.name}|${it.id}|${it.name.replace('|', ' ')}|${it.categoryId}|${it.icon.replace('|', ' ')}|${it.url}" }).apply()
    }
    fun moveAccount(ctx: Context, a: Activation, dir: Int) {
        val l = accounts(ctx).toMutableList()
        val i = l.indexOfFirst { it.server == a.server && it.username == a.username && it.type == a.type }
        val j = i + dir
        if (i < 0 || j < 0 || j >= l.size) return
        val t = l[i]; l[i] = l[j]; l[j] = t
        val arr = JSONArray(); l.forEach { arr.put(actJson(it)) }
        p(ctx).edit().putString("accounts", arr.toString()).apply()
    }
    private fun withPanel(item: StreamItem): StreamItem {
        if (item.categoryId.startsWith("PK|")) return item
        val pl = Session.playlist ?: return item
        return runCatching { item.copy(categoryId = "PK|" + Panels.key(pl) + "|" + item.categoryId) }.getOrDefault(item)
    }
    fun lastPanel(ctx: Context): String = p(ctx).getString("lastPanel", "") ?: ""
    // --- izleme geçmişi (son izlenenler) ---
    fun history(ctx: Context): List<StreamItem> = (p(ctx).getString("history", "") ?: "").split("\n").filter { it.isNotBlank() }.mapNotNull {
        val f = it.split("|")
        if (f.size < 6) null else StreamItem(f[1].toLongOrNull() ?: 0L, f[2], f[4], f[3], "",
            runCatching { StreamKind.valueOf(f[0]) }.getOrDefault(StreamKind.MOVIE), url = f[5])
    }
    fun addHistory(ctx: Context, item0: StreamItem, url: String) {
        val item = withPanel(item0)
        val key = "${item.kind.name}|${item.id}"
        val list = listOf("${item.kind.name}|${item.id}|${item.name.replace('|', ' ')}|${item.categoryId}|${item.icon.replace('|', ' ')}|$url") +
            history(ctx).filter { "${it.kind.name}|${it.id}" != key }
                .map { "${it.kind.name}|${it.id}|${it.name.replace('|', ' ')}|${it.categoryId}|${it.icon.replace('|', ' ')}|${it.url}" }
        // canlı kanallarda en fazla 30 kayıt; eski kayıtlar silinir
        var liveN = 0
        val kept = list.filter { val live = it.startsWith("LIVE|"); if (live) { liveN++; liveN <= 30 } else true }.take(70)
        p(ctx).edit().putString("history", kept.joinToString("\n")).apply()
    }
    fun removeHistory(ctx: Context, key: String) {
        val list = history(ctx).filter { "${it.kind.name}|${it.id}" != key }
            .map { "${it.kind.name}|${it.id}|${it.name.replace('|', ' ')}|${it.categoryId}|${it.icon.replace('|', ' ')}|${it.url}" }
        p(ctx).edit().putString("history", list.joinToString("\n")).apply()
    }
    fun chanKey(it: StreamItem) = "${it.kind.name}|${it.id}|${it.name}"
    fun hiddenChans(ctx: Context): Set<String> = p(ctx).getStringSet("hidden_chans", emptySet())?.toSet() ?: emptySet()
    fun setHiddenChans(ctx: Context, s: Set<String>) = p(ctx).edit().putStringSet("hidden_chans", s).apply()
    fun deletedChans(ctx: Context): Set<String> = p(ctx).getStringSet("deleted_chans", emptySet())?.toSet() ?: emptySet()
    fun setDeletedChans(ctx: Context, s: Set<String>) = p(ctx).edit().putStringSet("deleted_chans", s).apply()
    fun movedChans(ctx: Context): Map<String, String> = runCatching {
        val o = org.json.JSONObject(p(ctx).getString("moved_chans", "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.optString(it) }.filterValues { it.isNotBlank() }
    }.getOrDefault(emptyMap())
    fun setMovedChans(ctx: Context, m: Map<String, String>) = p(ctx).edit().putString("moved_chans", org.json.JSONObject(m as Map<String, Any>).toString()).apply()
    fun chanFilter(ctx: Context, list: List<StreamItem>): List<StreamItem> {
        val h = hiddenChans(ctx); val d = deletedChans(ctx); val m = movedChans(ctx)
        if (h.isEmpty() && d.isEmpty() && m.isEmpty()) return list
        return list.filter { val k = chanKey(it); k !in h && k !in d }.map { val n = m[chanKey(it)]; if (n != null && n != it.categoryId) it.copy(categoryId = n) else it }
    }
    fun hiddenCats(ctx: Context): Set<String> = p(ctx).getStringSet("hidden_cats", emptySet())?.toSet() ?: emptySet()
    fun setHiddenCats(ctx: Context, s: Set<String>) = p(ctx).edit().putStringSet("hidden_cats", s).apply()
    fun catOrder(ctx: Context, kind: String): List<String> = (p(ctx).getString("cat_order_$kind", "") ?: "").split(",").filter { it.isNotBlank() }
    fun setCatOrder(ctx: Context, kind: String, ids: List<String>) = p(ctx).edit().putString("cat_order_$kind", ids.joinToString(",")).apply()

    fun favIds(ctx: Context): Set<String> = p(ctx).getStringSet("favorite_ids", emptySet())?.toSet() ?: emptySet()
    fun setFavIds(ctx: Context, s: Set<String>) = p(ctx).edit().putStringSet("favorite_ids", s).apply()
    fun setLastPanel(ctx: Context, s: String) = p(ctx).edit().putString("lastPanel", s).apply()

    fun setBranding(ctx: Context, branding: Branding) {
        val json = JSONObject().put("app_name", CroxBrand.appName(branding.appName))
            .put("logo_url", CroxBrand.assetUrl(branding.logoUrl))
            .put("background_url", CroxBrand.assetUrl(branding.backgroundUrl))
            .put("server", branding.server).put("m3u_url", branding.m3uUrl)
            .put("panels", JSONTokener(branding.panelsJson).nextValue()).toString()
        p(ctx).edit().putString("branding", json).apply()
    }
}

/** Oturum bilgisini etkin liste */
object Session {
    @Volatile var playlist: Playlist? = null
}

/** TV kumandasıyla kanal değiştirmek için son açılan canlı kanal listesi. */
object LiveCache {
    var err: String = ""
    /** Her hesap (panel) için ayrı liste önbelleği: hesaplar arası geçiş anında olur. */
    private class Snap(val list: List<StreamItem>, val all: List<StreamItem>, val cats: List<Category>, val index: Int)
    private val snaps = java.util.concurrent.ConcurrentHashMap<String, Snap>()
    @Volatile var curKey: String = ""
    fun keyOf(server: String, user: String) = server.trim().trimEnd('/').lowercase() + "|" + user
    fun save() { if (curKey.isNotBlank() && all.isNotEmpty()) snaps[curKey] = Snap(list, all, cats, index) }
    fun restore(server: String, user: String): Boolean {
        val k = keyOf(server, user); val s = snaps[k] ?: return false
        list = s.list; all = s.all; cats = s.cats; index = s.index; curKey = k; return true
    }
    @Volatile var list: List<StreamItem> = emptyList()
    @Volatile var all: List<StreamItem> = emptyList()
    @Volatile var cats: List<Category> = emptyList()
    @Volatile var index: Int = -1
    fun step(d: Int): Int {
        if (list.isEmpty()) return -1
        val n = list.size
        index = ((index + d) % n + n) % n
        return index
    }
}

object UrlBuilder {
    /** get.php?username=..&password=.. linki bir Xtream panelidir; panel olarak açılır. */
    fun xtreamFromLink(raw: String): Triple<String, String, String>? {
        val u = runCatching { java.net.URI(raw.trim()) }.getOrNull() ?: return null
        if (u.path.orEmpty().trimEnd('/') != "/get.php" && !u.path.orEmpty().endsWith("/get.php")) return null
        val q = u.rawQuery.orEmpty().split("&").mapNotNull { it.split("=", limit = 2).takeIf { p -> p.size == 2 } }
            .associate { java.net.URLDecoder.decode(it[0], "UTF-8") to java.net.URLDecoder.decode(it[1], "UTF-8") }
        val user = q["username"].orEmpty(); val pass = q["password"].orEmpty()
        if (user.isBlank() || pass.isBlank()) return null
        return Triple("${u.scheme}://${u.authority}", user, pass)
    }

    fun clean(server: String) = server.trim().trimEnd('/').let {
        if (!it.startsWith("http")) "http://$it" else it
    }

    private fun credential(value: String) = java.net.URLEncoder.encode(value, "UTF-8")

    fun live(p: Playlist, s: StreamItem) =
        "${clean(p.server)}/live/${credential(p.username)}/${credential(p.password)}/${s.id}.${s.ext.ifBlank { "m3u8" }}"

    fun movie(p: Playlist, s: StreamItem) =
        "${clean(p.server)}/movie/${credential(p.username)}/${credential(p.password)}/${s.id}.${s.ext.ifBlank { "mp4" }}"

    fun seriesExt(p: Playlist, ep: Episode, ext: String) =
        "${clean(p.server)}/series/${credential(p.username)}/${credential(p.password)}/${ep.id}.$ext"

    fun series(p: Playlist, ep: Episode) =
        "${clean(p.server)}/series/${credential(p.username)}/${credential(p.password)}/${ep.id}.${ep.ext.ifBlank { "mp4" }}"
}

/** Ebeveyn kilidi: adı ya da kategorisi yetişkin içerik olan kanallar PIN ister. */
object ParentalLock {
    private val adult = Regex("(?i)(^|[^a-z0-9])(xxx|adult|erotic|porn|\\+18|18\\+|yetiskin|yetişkin)([^a-z0-9]|$)")
    private var unlockedUntil = 0L
    fun isAdult(name: String, cat: String): Boolean = adult.containsMatchIn(name) || adult.containsMatchIn(cat)
    fun isLocked(it: StreamItem): Boolean = isAdult(it.name, it.categoryId) && System.currentTimeMillis() > unlockedUntil
    fun unlock() { unlockedUntil = System.currentTimeMillis() + 30 * 60_000L }
}
