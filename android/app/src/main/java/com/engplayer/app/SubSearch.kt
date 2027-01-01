package com.engplayer.app

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File

/**
 * Panelde altyazısı olmayan film/diziler için internetten Türkçe altyazı arama.
 * Ayarlar → Altyazı API anahtarı ile SubDL (subdl.com) veya OpenSubtitles (opensubtitles.com) kullanılır.
 */
object SubSearch {
    data class Hit(val title: String, val lang: String, val link: String)

    private fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** Film/dizi adından yılı ayırır ve arama için sadeleştirir. */
    fun titleOf(raw: String): Pair<String, String> {
        val year = Regex("\\((\\d{4})\\)|-\\s*(\\d{4})\\s*$").find(raw)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }.orEmpty()
        val t = raw.replace(Regex("\\(\\d{4}\\)"), "").replace(Regex("-\\s*\\d{4}\\s*$"), "")
            .replace(Regex("\\b(4K|UHD|HD|FHD|TR|Dublaj|Dublajlı|Sansürsüz)\\b", RegexOption.IGNORE_CASE), "")
            .trim(' ', '-', '.', ':')
        return t to year
    }

    suspend fun search(ctx: android.content.Context, rawName: String, episode: Boolean = false): List<Hit> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val (title, year) = titleOf(rawName)
            if (title.isBlank()) return@withContext emptyList()
            when (Prefs.subProvider(ctx)) {
                "os" -> openSubtitles(ctx, title, year, episode)
                else -> subdl(ctx, title, year, episode)
            }
        }

    private fun subdl(ctx: android.content.Context, title: String, year: String, episode: Boolean): List<Hit> {
        val key = Prefs.subApiKey(ctx); if (key.isBlank()) return emptyList()
        val url = "https://api.subdl.com/api/v1/subtitles?api_key=${q(key)}&languages=TR&type=${if (episode) "tv" else "movie"}" +
            "&film_name=${q(title)}" + (if (year.isNotBlank()) "&year=$year" else "") + "&subs_per_page=10"
        val body = subHttp.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string() ?: "" }
        val root = JSONObject(body)
        if (!root.optBoolean("status", true)) throw Exception(root.optString("error", "Anahtar geçersiz"))
        val data = root.optJSONArray("subtitles") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val o = data.getJSONObject(i)
            val subs = o.optJSONArray("subtitles") ?: return@mapNotNull null
            val s0 = if (subs.length() > 0) subs.getJSONObject(0) else return@mapNotNull null
            val u = s0.optString("url"); if (u.isBlank()) null else Hit(o.optString("release_name", o.optString("name", title)), "tr", "https://dl.subdl.com" + u)
        }
    }

    private fun openSubtitles(ctx: android.content.Context, title: String, year: String, episode: Boolean): List<Hit> {
        val key = Prefs.subApiKey(ctx); if (key.isBlank()) return emptyList()
        val url = "https://api.opensubtitles.com/api/v1/subtitles?languages=tr&type=${if (episode) "episode" else "movie"}" +
            "&query=${q(title)}" + (if (year.isNotBlank()) "&year=$year" else "") + "&order_by=download_count&per_page=8"
        val req = Request.Builder().url(url).header("Api-Key", key).header("User-Agent", "CROXTV v1.0").build()
        val root = JSONObject(subHttp.newCall(req).execute().use { it.body?.string() ?: "" })
        val data = root.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val attrs = data.getJSONObject(i).optJSONObject("attributes") ?: return@mapNotNull null
            val files = attrs.optJSONArray("files") ?: return@mapNotNull null
            if (files.length() == 0) return@mapNotNull null
            val id = files.getJSONObject(0).optInt("file_id"); if (id <= 0) return@mapNotNull null
            // indirme bağlantısı, tek tek alınır (günlük kota sınırlı)
            val res = runCatching {
                val rq = Request.Builder().url("https://api.opensubtitles.com/api/v1/downloads").header("Api-Key", key)
                    .header("User-Agent", "CROXTV v1.0").header("Accept", "application/json")
                    .post(JSONObject().put("file_id", id).toString().toRequestBody("application/json".toMediaType())).build()
                JSONObject(subHttp.newCall(rq).execute().use { it.body?.string() ?: "" }).optString("link")
            }.getOrDefault("")
            if (res.isBlank()) null else Hit(attrs.optString("release", title), "tr", res)
        }
    }

    /** Altyazıyı indirir, UTF-8'e çevirir (Türkçe karakterler bozulmasın). */
    fun download(ctx: android.content.Context, url: String, name: String): File? = runCatching {
        val f = File(ctx.cacheDir, "sub_web_" + name.hashCode() + ".srt")
        if (f.exists() && f.length() > 0) return f
        val bytes = subHttp.newCall(Request.Builder().url(url).header("User-Agent", "CROXTV v1.0").build()).execute().use { it.body?.bytes() } ?: return null
        val txt = if (bytes.size > 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) return null // .zip içerik desteklenmez
        else decode(bytes)
        f.writeText(txt, Charsets.UTF_8); f
    }.getOrNull()

    private fun decode(b: ByteArray): String = runCatching { b.toString(Charsets.UTF_8) }.getOrElse { String(b, Charsets.ISO_8859_1) }
        .let { s -> if (s.count { it == '\uFFFD' } > 3) String(b, java.nio.charset.Charset.forName("windows-1254")) else s.replace("\uFEFF", "") }

    /** OkHttp istemcisi (altyazı siteleri için). */
    private val subHttp by lazy {
        okhttp3.OkHttpClient.Builder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).followRedirects(true).build()
    }
}
