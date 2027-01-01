package com.engplayer.app

import android.content.Context
import android.provider.Settings
import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray

/** Tek sunucu ayarı: yeni aktivasyon sunucusunu değiştirmek için yalnızca API_BASE yeterlidir. */
object Net { val base: String get() = BuildConfig.API_BASE.trimEnd('/') }

object DeviceIdentity {
    fun mac(ctx: Context): String {
        Prefs.deviceMac(ctx)?.let { return it }
        val hardware = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val preferred = listOf("wlan0", "eth0") + interfaces.map { it.name }
            preferred.distinct().firstNotNullOfOrNull { wanted ->
                interfaces.firstOrNull { it.name == wanted }?.hardwareAddress?.takeIf { it.size == 6 }?.joinToString(":") {
                    "%02X".format(Locale.US, it.toInt() and 0xff)
                }
            }
        }.getOrNull()
        val androidId = runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull()
        val stableFallback = androidId?.takeIf { it.isNotBlank() }?.let {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).take(6).joinToString(":") {
                "%02X".format(Locale.US, it.toInt() and 0xff)
            }
        }
        val mac = hardware ?: stableFallback ?: UUID.randomUUID().toString().take(12).chunked(2)
            .joinToString(":").uppercase(Locale.US)
        Prefs.setDeviceMac(ctx, mac)
        return mac
    }
}

object ActivationQrPayload {
    private var siteCache = ""
    fun setSite(s: String) { if (s.isNotBlank()) siteCache = s }
    /** QR, müşteri sitesini açar (MAC hazır); site adresi branding'den gelir. */
    fun url(mac: String): String {
        val site = siteCache.ifBlank { com.engplayer.app.BuildConfig.SITE_URL }
        return if (site.isBlank()) "${Net.base}/?mac=$mac" else "$site/?mac=$mac"
    }
}

fun activationQr(mac: String): Bitmap {
    val size = 640
    val matrix = QRCodeWriter().encode(ActivationQrPayload.url(mac), BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
    val pixels = IntArray(size * size)
    for (y in 0 until size) for (x in 0 until size) {
        pixels[y * size + x] = if (matrix[x, y]) 0xff111317.toInt() else 0xffffffff.toInt()
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

object ActivationApi {
    /** Yönetim panelindeki "panel kodu" (ör. 2, P1) → sunucu adresi. */
    suspend fun panelServer(code: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${Net.base}/api/panel/" + java.net.URLEncoder.encode(code.trim(), "UTF-8")).build()
            XtreamClient.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                org.json.JSONObject(r.body?.string() ?: "{}").optString("server").ifBlank { null }
            }
        }.getOrNull()
    }

    suspend fun check(ctx: Context, mac: String): Activation = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("${Net.base}/api/device/${mac.trim()}").build()
        XtreamClient.http.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw Exception("Sunucuya bağlanılamadı (${response.code})")
            val json = response.body?.string() ?: throw Exception("Sunucu yanıtı boş")
            val obj = JSONObject(json)
            // sunucu yanıtı YALNIZ bellekte kontrol edilir; kayıtlı giriş üzerine yazılmaz
            Prefs.activationFromJson(obj.toString())
        }
    }
}

object SiteApi {
    /** Yöneticinin liste ekleme ayarı: kapalı mı, şifre var mı. Sunucuya ulaşılamazsa açık kabul edilir. */
    suspend fun info(): Pair<Boolean, Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${Net.base}/api/site").build()
            XtreamClient.http.newCall(req).execute().use { r ->
                val o = JSONObject(r.body?.string() ?: "{}")
                (o.optBoolean("selfInstall", true)) to o.optBoolean("needPass", false)
            }
        }.getOrDefault(true to false)
    }
    /** Liste ekleme şifresini sunucuda doğrula; hatalıysa mesajla hata fırlatır. */
    suspend fun checkPass(pass: String) = withContext(Dispatchers.IO) {
        val body = okhttp3.RequestBody.create("application/json".toMediaType(), JSONObject().put("pass", pass).toString())
        val req = Request.Builder().url("${Net.base}/api/selfcheck").post(body).build()
        XtreamClient.http.newCall(req).execute().use { r ->
            val o = JSONObject(r.body?.string() ?: "{}")
            if (o.optString("status") != "ok") throw Exception(o.optString("message", "Liste ekleme kapalı"))
        }
    }
}

object PanelApi {
    /** Panel kodu → sunucu adresi arka planda gelir; müşteri yalnızca kullanıcı adı ve şifre girer. */
    suspend fun list(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("${Net.base}/api/panels").header("Accept", "application/json").build()
        XtreamClient.http.newCall(req).execute().use { r ->
            val arr = JSONArray(r.body?.string().orEmpty())
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { o ->
                o.optString("panel_code").takeIf { it.isNotBlank() }?.let { Pair(it, o.optString("name")) } } }
        }
    }

    suspend fun lookup(panelCode: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(panelCode.trim(), "UTF-8").replace("+", "%20")
        val req = Request.Builder().url("${Net.base}/api/panel/$encoded").header("Accept", "application/json").build()
        XtreamClient.http.newCall(req).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val o = runCatching { JSONObject(body) }.getOrNull()
            if (!response.isSuccessful || o?.optString("status") != "ok")
                throw Exception(o?.optString("message").orEmpty().ifBlank { "Panel kodu bulunamadı." })
            Pair(o.optString("name"), o.optString("server"))
        }
    }
}

object CodeApi {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun check(code: String): CodeDetails = withContext(Dispatchers.IO) {
        val encodedCode = java.net.URLEncoder.encode(code.trim(), "UTF-8").replace("+", "%20")
        val req = Request.Builder().url("${Net.base}/api/code/$encodedCode")
            .header("Accept", "application/json").build()
        XtreamClient.http.newCall(req).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val details = runCatching { CodeDetails().fromJson(body) }.getOrElse {
                throw Exception(if (response.isSuccessful) "Kod yanıtı geçersiz." else "Kod kontrol edilemedi (${response.code}).")
            }
            if (!response.isSuccessful || details.status != "ok") {
                throw Exception(details.message.ifBlank { "Kod geçersiz veya kontrol edilemedi." })
            }
            details
        }
    }

    suspend fun activateFreeList(code: String, mac: String, name: String, username: String = "", password: String = "") = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("code", code.trim()).put("mac", mac)
            .put("name", name.ifBlank { "Misafir" }).toString()
        val withCredentials = JSONObject(payload)
        if (username.isNotBlank()) withCredentials.put("username", username)
        if (password.isNotBlank()) withCredentials.put("password", password)
        val req = Request.Builder().url("${Net.base}/api/code/activate")
            .post(withCredentials.toString().toRequestBody(jsonMediaType)).header("Accept", "application/json").build()
        XtreamClient.http.newCall(req).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val details = runCatching { CodeDetails().fromJson(body) }.getOrElse {
                throw Exception(if (response.isSuccessful) "Aktivasyon yanıtı geçersiz." else "Liste yüklenemedi (${response.code}).")
            }
            if (!response.isSuccessful || details.status != "ok") {
                throw Exception(details.message.ifBlank { "Liste yüklenemedi." })
            }
        }
    }
}

fun activatePlaylist(ctx: Context, activation: Activation) {
    if (activation.status != "active") return
    val type = if (activation.type.equals("xtream", true)) SourceType.XTREAM else SourceType.M3U
    val playlist = Playlist(
        id = 1L, name = activation.name.ifBlank { "Üyeliğim" }, type = type,
        server = activation.server, username = activation.username, password = activation.password,
        m3uUrl = activation.url
    )
    Session.playlist = playlist
    Prefs.setActivation(ctx, activation)
    runCatching { Prefs.setLastSig(ctx, Prefs.sig(activation)) }
    Prefs.savePlaylists(ctx, listOf(playlist))
    Prefs.setCurrentId(ctx, 1L)
    if (activation.panel.isNotBlank()) Prefs.setLastPanel(ctx, activation.panel)
    Repo.clear()
}

fun clearAccount(ctx: Context) {
    Session.playlist = null
    Prefs.clearActivation(ctx)
    Prefs.savePlaylists(ctx, emptyList())
    Prefs.setCurrentId(ctx, -1L)
    Repo.clear()
}
