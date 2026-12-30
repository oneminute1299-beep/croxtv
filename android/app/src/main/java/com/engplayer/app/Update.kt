package com.engplayer.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Uygulama içinden güncelleme: GitHub son sürümünü kontrol eder, APK'yı indirip kurulum ekranını açar. */
object Update {
    private const val REPO = "oneminute1299-beep/croxtv"
    private val ASSET get() = BuildConfig.APK_ASSET
    private val LATEST get() = "https://github.com/oneminute1299-beep/croxtv/releases/latest/download/" + ASSET
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    data class Info(val version: String, val apkUrl: String, val notes: String)

    fun currentVersion(ctx: Context): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    private fun code(v: String): Int = v.trim().removePrefix("v").split('.').mapNotNull { it.toIntOrNull() }
        .let { p -> (p.getOrNull(0) ?: 0) * 10000 + (p.getOrNull(1) ?: 0) * 100 + (p.getOrNull(2) ?: 0) }

    fun isNewer(latest: String, current: String) = latest.isNotBlank() && current.isNotBlank() && code(latest) > code(current)

    suspend fun latest(): Info? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(API).header("Accept", "application/vnd.github+json")
                .header("User-Agent", "CROXTV").build()
            XtreamClient.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                val o = JSONObject(r.body?.string() ?: "{}")
                val assets = o.optJSONArray("assets")
                var url = LATEST
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name").equals(ASSET, true)) { url = a.optString("browser_download_url"); break }
                }
                Info(o.optString("tag_name").removePrefix("v"), url, o.optString("body"))
            }
        }.getOrNull()
    }

    /** Yeni sürüm varsa döndürür (sürüm günü aynı sürüm için tekrar uyarı göstermez). */
    suspend fun check(ctx: Context, skipToday: Boolean = true): Info? {
        val info = latest() ?: return null
        if (!isNewer(info.version, currentVersion(ctx))) return null
        if (skipToday && Prefs.updDismissed(ctx) == info.version) return null
        return info
    }

    suspend fun download(ctx: Context, url: String, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "upd").apply { mkdirs() }
        val out = File(dir, ASSET)
        val req = Request.Builder().url(url).header("User-Agent", "CROXTV").build()
        XtreamClient.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("İndirilemedi (${r.code})")
            val total = r.body?.contentLength() ?: -1L
            val body = r.body ?: throw Exception("Boş yanıt")
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
                    while (input.read(buf).also { n = it } > 0) {
                        o.write(buf, 0, n); done += n
                        if (total > 0) onProgress((done * 100 / total).toInt().coerceIn(0, 100))
                    }
                }
            }
        }
        out
    }

    /** "Bilinmeyen kaynaklar" izni açık mı; değilse ayarlar ekranını açar ve false döner. */
    fun canInstall(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 26) return ctx.packageManager.canRequestPackageInstalls()
        return true
    }

    fun openInstallSettings(ctx: Context) = runCatching {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun install(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", file)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }
}
