package com.engplayer.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class XtreamClient(private val p: Playlist) {

    companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val base = UrlBuilder.clean(p.server)
    private val auth = "username=${p.username}&password=${p.password}"

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", "CROXTV/1.0").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("Sunucu hatası: ${r.code}")
            r.body?.string() ?: ""
        }
    }

    private fun obj(text: String): JSONObject {
        val t = text.trim()
        if (!t.startsWith("{") && !t.startsWith("[")) throw Exception("Geçersiz yanıt. Sunucu adresini kontrol edin.")
        return JSONObject(t)
    }

    suspend fun authenticate(): String {
        val o = obj(get("$base/player_api.php?$auth"))
        val info = o.optJSONObject("user_info")
        if (info == null || info.optString("auth", "0") == "0") {
            throw Exception(info?.optString("message").takeUnless { it.isNullOrBlank() } ?: "Kullanıcı adı veya şifre hatalı")
        }
        return info.optString("username", p.username)
    }

    private fun parseList(json: JSONArray, kind: StreamKind): List<StreamItem> {
        val out = mutableListOf<StreamItem>()
        for (i in 0 until json.length()) {
            val o = json.optJSONObject(i) ?: continue
            val id = o.optLong("stream_id", o.optLong("series_id", 0))
            val name = o.optString("name", "Bilinmeyen")
            if (id == 0L) continue
            out.add(
                StreamItem(
                    id = id,
                    name = name.trim(),
                    icon = o.optString("stream_icon", o.optString("cover")),
                    categoryId = o.optString("category_id"),
                    ext = o.optString("container_extension"),
                    kind = kind,
                    rating = o.optString("rating", o.optString("rating_5based"))
                )
            )
        }
        return out
    }

    private fun parseCats(json: JSONArray): List<Category> {
        val out = mutableListOf<Category>()
        for (i in 0 until json.length()) {
            val o = json.optJSONObject(i) ?: continue
            out.add(Category(o.optString("category_id"), o.optString("category_name", "Diğer")))
        }
        return out
    }

    private suspend fun callArr(url: String): JSONArray {
        val t = get(url).trim()
        if (t.startsWith("[")) return JSONArray(t)
        if (t.startsWith("{")) return JSONArray().put(JSONObject(t))
        return JSONArray()
    }

    suspend fun categories(kind: StreamKind): List<Category> =
        parseCats(callArr("$base/player_api.php?$auth&action=get_${kind.api}_categories"))

    suspend fun streams(kind: StreamKind): List<StreamItem> =
        parseList(callArr("$base/player_api.php?$auth&action=get_${kind.api}_streams"), kind).sortedBy { it.name.lowercase() }

    suspend fun seriesInfo(seriesId: Long): List<Season> = withContext(Dispatchers.IO) {
        val o = obj(get("$base/player_api.php?$auth&action=get_series_info&series_id=$seriesId"))
        val eps = o.optJSONObject("episodes") ?: return@withContext emptyList()
        val seasons = mutableListOf<Season>()
        for (key in eps.keys()) {
            val arr = eps.optJSONArray(key) ?: continue
            val list = mutableListOf<Episode>()
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val info = e.optJSONObject("info")
                val title = info?.optString("name").takeUnless { it.isNullOrBlank() }
                    ?: "Bölüm ${e.optInt("episode_num")}"
                list.add(
                    Episode(
                        id = e.optLong("id"),
                        title = title,
                        season = e.optString("season").toIntOrNull() ?: key.toIntOrNull() ?: 1,
                        ep = e.optInt("episode_num"),
                        ext = e.optString("container_extension"),
                        icon = info?.optString("movie_image").orEmpty()
                    )
                )
            }
            seasons.add(Season(key.toIntOrNull() ?: seasons.size + 1, list.sortedBy { it.ep }))
        }
        seasons.sortedBy { it.number }
    }

    suspend fun shortEpg(streamId: Long): List<EpgEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val o = obj(get("$base/player_api.php?$auth&action=get_short_epg&stream_id=$streamId&limit=8"))
            val arr = o.optJSONArray("epg_listings") ?: return@runCatching emptyList()
            val out = mutableListOf<EpgEntry>()
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                out.add(
                    EpgEntry(
                        title = decode(e.optString("title")),
                        description = decode(e.optString("description")),
                        start = e.optString("start"),
                        end = e.optString("end")
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun decode(s: String): String = runCatching {
        String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8).trim()
    }.getOrDefault(s)
}

object M3U {
    suspend fun load(url: String): List<StreamItem> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url.trim()).header("User-Agent", "CROXTV/1.0").build()
        val text = XtreamClient.http.newCall(req).execute().use {
            if (!it.isSuccessful) throw Exception("Liste indirilemedi: ${it.code}")
            it.body?.string() ?: ""
        }
        parse(text)
    }

    fun parse(text: String): List<StreamItem> {
        val out = mutableListOf<StreamItem>()
        var name = ""
        var logo = ""
        var group = ""
        var idx = 1L
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                name = Regex(",(.*)$").find(line)?.groupValues?.get(1)?.trim() ?: ""
                logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: "Genel"
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (name.isNotEmpty() || line.contains("://")) {
                    val lower = (name + " " + group).lowercase()
                    val kind = when {
                        lower.contains("film") || lower.contains("movie") || lower.contains("sinema") -> StreamKind.MOVIE
                        lower.contains("dizi") || lower.contains("series") || lower.contains("serie") -> StreamKind.SERIES
                        else -> StreamKind.LIVE
                    }
                    out.add(StreamItem(idx, name.ifBlank { "Kanal $idx" }, logo, group, "", kind, url = line))
                    idx++
                }
                name = ""; logo = ""
            }
        }
        return out
    }
}
