package com.engplayer.app

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import kotlinx.coroutines.delay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun FocusCard(
    onClick: () -> Unit, modifier: Modifier = Modifier, requester: FocusRequester? = null,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp), onFocused: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val m = Modifier.clip(shape)
        .background(if (focused) if (UiTheme.light) Cyan.copy(alpha = .25f) else Cyan.copy(alpha = .22f) else if (UiTheme.light) Color(0xFFF7F9FB) else PanelBg)
        .border(2.dp, if (focused) Cyan else Color.Transparent, shape)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused?.invoke() }
        .clickable(onClick = onClick)
    Column(modifier = if (requester == null) modifier.then(m) else modifier.focusRequester(requester).then(m), content = content)
}

@Composable
fun ActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, requester: FocusRequester? = null) {
    FocusCard(onClick, modifier, requester) {
        Text(text, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp), fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Header(text: String, sub: String = "") {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (sub.isNotBlank()) Text(sub, color = Gray2, fontSize = 16.sp)
    }
}

@Composable
fun PosterCard(item: StreamItem, onClick: () -> Unit, requester: FocusRequester? = null, modifier: Modifier = Modifier, posterHeight: androidx.compose.ui.unit.Dp? = null) {
    FocusCard(onClick, modifier) {
        Column(Modifier.fillMaxWidth()) {
            AsyncImage(model = item.icon, contentDescription = item.name, contentScale = ContentScale.Crop,
                modifier = (if (posterHeight != null) Modifier.fillMaxWidth().height(posterHeight) else Modifier.fillMaxWidth().aspectRatio(.68f)).background(UiTheme.panelSoft))
            Text(item.name, modifier = Modifier.padding(if (posterHeight != null) 4.dp else 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun ExitDialog(onCancel: () -> Unit, onExit: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel,
        title = { Text("Uygulamadan Çıkış") }, text = { Text("Çıkmak istediğinize emin misiniz?") },
        confirmButton = { ActionButton("EVET", onExit) }, dismissButton = { ActionButton("İPTAL ET", onCancel) })
}

@Composable
fun BrandedTextField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, password: Boolean = false, requester: FocusRequester? = null, placeholder: String = "") {
    // Şifre ilk başta açık gelir; göz simgesiyle gizlenip gösterilebilir.
    var show by remember { mutableStateOf(true) }
    OutlinedTextField(value, onChange, label = { Text(label) }, placeholder = if (placeholder.isNotBlank()) { { Text(placeholder) } } else null, singleLine = true,
        visualTransformation = if (password && !show) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        trailingIcon = if (password && BuildConfig.PHONE) ({ Text(if (show) "\uD83D\uDC41 Gizle" else "\uD83D\uDC40 Göster", color = com.engplayer.app.Cyan, modifier = Modifier.clickable { show = !show }) }) else null,
        modifier = modifier.fillMaxWidth().then(if (requester != null) Modifier.focusRequester(requester) else Modifier))
}

@Composable
fun ActivationScreen(branding: Branding, onActive: () -> Unit, onExit: () -> Unit, onRefreshBranding: suspend () -> Unit, onLogout: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val mac = remember { DeviceIdentity.mac(ctx) }
    remember(branding.siteUrl) { ActivationQrPayload.setSite(branding.siteUrl) }
    val qr = remember(mac, branding.siteUrl) { activationQr(mac) }
    var state by remember { mutableStateOf(Activation()) }
    var checking by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    var clicks by remember { mutableIntStateOf(0) }
    var manual by remember { mutableStateOf(false) }
    var exit by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    BackHandler { exit = true }
    LaunchedEffect(generation) {
        state = Activation()
        error = ""
        while (isActive) {
            checking = true
            runCatching { ActivationApi.check(ctx, mac) }.onSuccess {
                state = it
                error = ""
                // Cihaz zaten bir hesaba bağlıysa (ör. çıkış sonrası) otomatik geçme; butonla onayla.
                // Hesaplarım'a eklemek için yine sunucudan gelen bilgiyi kaydet.
                if (it.status == "active" && Prefs.accounts(ctx).isEmpty()) {
                    activatePlaylist(ctx, it)
                    onActive()
                    return@LaunchedEffect
                }
                if (it.status == "suspended" || it.status == "expired") return@LaunchedEffect
            }.onFailure { error = "Bağlantı kurulamadı. Tekrar deneniyor... (${it.message})" }
            checking = false
            delay(4000)
        }
    }
    LaunchedEffect(clicks) { if (clicks > 0) { delay(2000); clicks = 0 } }
    LaunchedEffect(Unit) { firstFocus.requestFocus() }
    BrandBackground(branding) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > 640.dp
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 32.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 20.dp)) {
                    Box(Modifier.clickable {
                        clicks++
                        if (clicks == 5) manual = true
                    }) { Logo(branding, if (wide) 100.dp else 80.dp) }
                    Spacer(Modifier.width(20.dp))
                    Text(branding.appName, fontSize = if (wide) 48.sp else 34.sp, fontWeight = FontWeight.Black,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (manual) {
                    ManualLogin(ctx, onActive)
                } else {
                    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(qr.asImageBitmap(), "Aktivasyon QR kodu", Modifier.size(320.dp))
                        Column(Modifier.widthIn(max = 500.dp)) {
                            ActivationInfo(mac)
                            ActivationStatus(state, checking, error, generation, { generation++; scope.launch { onRefreshBranding() } }, { exit = true }, onLogout, onActive)
                        }
                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ActivationInfo(mac)
                        Spacer(Modifier.height(16.dp))
                        Image(qr.asImageBitmap(), "Aktivasyon QR kodu", Modifier.size(260.dp))
                        Spacer(Modifier.height(16.dp))
                        ActivationStatus(state, checking, error, generation, { generation++; scope.launch { onRefreshBranding() } }, { exit = true }, onLogout, onActive)
                    }
                    CodeActivation(branding, mac, onActive, { generation++ })
                    Spacer(Modifier.height(16.dp))
                    ActionButton("Çıkış", { exit = true }, requester = firstFocus)
                }
            }
        }
    }
    if (exit) ExitDialog({ exit = false }, { exit = false; onExit() })
}

@Composable
private fun ActivationInfo(mac: String) {
    Column {
        Text("MAC Adresi", fontSize = 17.sp, color = Gray2)
        Text(mac, fontSize = 32.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
        Text("Siteden (web adresi) bu MAC adresiyle playlist yükleyin, uygulama otomatik açılacak.",
            fontSize = 20.sp, lineHeight = 29.sp)
    }
}

/** Marka panelleri + yönetim panelindeki (Worker) tüm paneller: (görünen ad, sunucu, panel kodu). */
@Composable
private fun allPanels(branding: Branding): List<Triple<String, String, String>> {
    val brand = remember(branding.panelsJson) { branding.panelList() }
    var api by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    LaunchedEffect(Unit) { runCatching { PanelApi.list() }.onSuccess { api = it } }
    return remember(brand, api) {
        val b = brand.map { Triple(it.name, it.server, "") }
        val a = api.map { Triple(it.second.ifBlank { it.first }, "", it.first) }
        (b + a).distinctBy { if (it.second.isNotBlank()) UrlBuilder.clean(it.second) else "c:" + it.third }
    }
}

@Composable
private fun CodeActivation(branding: Branding, mac: String, onActive: () -> Unit, onPollRestart: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val panels = allPanels(branding)
    var code by rememberSaveable(mac) { mutableStateOf("") }
    var name by rememberSaveable(mac) { mutableStateOf("") }
    var details by remember { mutableStateOf<CodeDetails?>(null) }
    var type by rememberSaveable { mutableIntStateOf(0) }
    var url by rememberSaveable(mac) { mutableStateOf("") }
    var server by rememberSaveable(mac) { mutableStateOf("") }
    var username by rememberSaveable(mac) { mutableStateOf("") }
    var password by rememberSaveable(mac) { mutableStateOf("") }
    var selectedPanel by rememberSaveable { mutableStateOf("") }
    var boundPanel by rememberSaveable { mutableStateOf(false) }
    var pcode by rememberSaveable(mac) { mutableStateOf("") }
    var pcBusy by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var inbox by remember { mutableStateOf(false) }
    fun pickPanel(p: Triple<String, String, String>) {
        selectedPanel = p.first; boundPanel = true; error = ""
        if (p.second.isNotBlank()) server = p.second else {
            server = p.third
            scope.launch {
                pcBusy = true
                runCatching { PanelApi.lookup(p.third) }.onSuccess { (_, sv) -> server = sv }
                    .onFailure { error = it.message ?: "Panel bulunamadı." }
                pcBusy = false
            }
        }
    }
    LaunchedEffect(panels) {
        if (selectedPanel.isBlank() && server.isBlank() && panels.isNotEmpty()) pickPanel(panels.first())
    }

    fun checkCode() {
        if (checking || loading) return
        if (code.isBlank()) { error = "Lütfen kod girin."; return }
        scope.launch {
            checking = true
            error = ""
            details = null
            loaded = false
            runCatching { CodeApi.check(code) }.onSuccess { info ->
                details = info
                url = info.url
                username = info.username
                password = info.password
                type = if (info.type.equals("xtream", true)) 1 else 0
                server = info.server
                if (type == 1) boundPanel = true
                selectedPanel = panels.firstOrNull { p ->
                    p.second.isNotBlank() && UrlBuilder.clean(p.second) == UrlBuilder.clean(info.server)
                }?.first ?: info.panel
                if (type == 1 && server.isBlank() && panels.isNotEmpty()) pickPanel(panels.first())
            }.onFailure { error = it.message ?: "Kod kontrol edilemedi." }
            checking = false
        }
    }

    Column(Modifier.widthIn(max = 900.dp).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Kod ile ücretsiz kanal listesi", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth > 620.dp
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    BrandedTextField("Kod", code, { code = it; details = null; error = ""; loaded = false },
                        modifier = Modifier.weight(1f), placeholder = "Örn. 1122")
                    if (wide) ActionButton(if (checking) "Kontrol ediliyor..." else "Kontrol et", ::checkCode)
                    FocusCard({ inbox = true }) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 23.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Inbox, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("İnbox", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (!wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ActionButton(if (checking) "Kontrol ediliyor..." else "Kontrol et", ::checkCode)
                    Text("Ücretsiz kodunuzu girin", color = Gray2, fontSize = 14.sp)
                }
            }
        }
        details?.let { info -> if (info.label.isNotBlank()) Text(info.label, color = Cyan, fontSize = 20.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton("M3U Link", { type = 0; error = "" })
            ActionButton("Xtream Codes", { type = 1; error = "" })
        }
        if (type == 0) {
            BrandedTextField("M3U Link", url, { url = it; error = "" }, placeholder = "https://sunucu/kanallar.m3u")
        } else if (boundPanel) {
            // Panel arka planda bağlı: müşteri yalnızca kullanıcı adı ve şifre girer.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Link, contentDescription = null, tint = Cyan)
                Column(Modifier.weight(1f)) {
                    Text("Bağlı panel: " + selectedPanel.ifBlank { "Aktif" }, color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Kullanıcı adınızı ve şifrenizi girin.", color = Gray2, fontSize = 13.sp, maxLines = 1)
                }
                ActionButton("Panel değiştir", { boundPanel = false; selectedPanel = ""; server = ""; username = ""; password = "" })
            }
            BrandedTextField("Kullanıcı adı", username, { username = it; error = "" })
            BrandedTextField("Şifre", password, { password = it; error = "" }, password = true)
        } else {
            if (selectedPanel.isNotBlank() || server.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Link, contentDescription = null, tint = Cyan)
                    Text("Panel: " + selectedPanel.ifBlank { "Seçildi" }, color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f))
                    ActionButton("Değiştir", { selectedPanel = ""; server = ""; username = ""; password = "" })
                }
            }
            if (selectedPanel.isBlank()) BrandedTextField("Panel kodu", pcode, { pcode = it; error = "" }, placeholder = "Panel numarasını yazın (ör. 1111)")
            LaunchedEffect(pcode) {
                val c = pcode.trim()
                if (c.isBlank()) return@LaunchedEffect
                delay(450)
                if (pcode.trim() != c) return@LaunchedEffect
                pcBusy = true; error = ""
                runCatching { PanelApi.lookup(c) }
                    .onSuccess { (n, sv) -> selectedPanel = n; server = sv; boundPanel = true }
                    .onFailure { error = it.message ?: "Panel kodu bulunamadı." }
                pcBusy = false
            }
            if (selectedPanel.isBlank()) Text("Panel kodunuzu yazın ya da aşağıdan panel seçin.",
                color = Gray2, fontSize = 14.sp)
            if (selectedPanel.isBlank() && panels.isNotEmpty()) {
                Text("Panel seçin", color = Gray2, fontSize = 15.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(panels) { panel ->
                        FocusCard({ if (!pcBusy) pickPanel(panel) }) {
                            Column(Modifier.background(if (selectedPanel == panel.first) Cyan.copy(alpha = .3f) else Color.Transparent)
                                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(panel.first, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            // Sunucu adresi hiçbir yerde gösterilmez: panel seçilince gizli tutulur.
            if (panels.isEmpty() && selectedPanel.isBlank()) {
                BrandedTextField("Panel sunucu adresi", server, { server = it; selectedPanel = ""; error = "" },
                    placeholder = "https://iptv.sunucu.com:8080")
            }
            BrandedTextField("Kullanıcı adı", username, { username = it; error = "" })
            BrandedTextField("Şifre", password, { password = it; error = "" }, password = true)
        }
        BrandedTextField("Adınız (isteğe bağlı)", name, { name = it },
            placeholder = if (details == null) "Abone" else "Misafir", modifier = Modifier.widthIn(max = 480.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionButton(if (loading) "Yükleniyor..." else if (details == null) "Giriş Yap" else "Yükle", {
                if (loading || loaded) return@ActionButton
                error = when {
                    type == 0 && url.isBlank() -> "M3U Link adresini girin."
                    type == 1 && server.isBlank() -> "Panel sunucu adresini girin."
                    type == 1 && username.isBlank() -> "Kullanıcı adını girin."
                    type == 1 && password.isBlank() -> "Şifreyi girin."
                    else -> ""
                }
                if (error.isNotBlank()) return@ActionButton
                scope.launch {
                    loading = true
                    val info = details
                    runCatching {
                        if (info != null) {
                            CodeApi.activateFreeList(info.code.ifBlank { code }, mac, name, username, password)
                            loaded = true
                            onPollRestart()
                        } else {
                            val x = if (type == 0) UrlBuilder.xtreamFromLink(url) else null
                            val isXt = type == 1 || x != null
                            val activation = Activation(
                                status = "active", name = name.ifBlank { "Abone" },
                                type = if (isXt) "xtream" else "m3u",
                                url = if (!isXt) url.trim() else "",
                                server = if (isXt) UrlBuilder.clean(x?.first ?: server) else "",
                                username = if (isXt) (x?.second ?: username.trim()) else "",
                                password = if (isXt) (x?.third ?: password) else "",
                                panel = if (isXt) selectedPanel.ifBlank {
                                    panels.firstOrNull { p -> p.second.isNotBlank() && UrlBuilder.clean(p.second) == UrlBuilder.clean(server) }?.first.orEmpty()
                                } else ""
                            )
                            // girişten önce hesabı doğrula: hatalı bilgi ya da panel 403 verirse mesaj göster
                            if (isXt) XtreamClient(Playlist(1, "", SourceType.XTREAM, activation.server, activation.username, activation.password)).authenticate()
                            activatePlaylist(ctx, activation)
                            onActive()
                        }
                    }.onFailure { error = it.message ?: "Giriş kaydedilemedi." }
                    loading = false
                }
            })
            if (details == null) Text("Kod olmadan M3U veya Xtream bilgileriyle giriş yapabilirsiniz.", color = Gray2, fontSize = 14.sp)
            else if (details?.needsLogin == true && username.isBlank()) {
                Text("Kodun kullanıcı adı ve şifresini girin.", color = Gray2, fontSize = 14.sp)
            }
        }
        if (loaded) Text("Yüklendi, liste geliyor...", color = Cyan, fontSize = 20.sp)
        if (error.isNotBlank()) Text(error, color = Accent, fontSize = 16.sp)
    }
    if (inbox) {
        InboxDialog(branding, mac, { inbox = false }, {
            inbox = false
            onActive()
        })
    }
}

@Composable
private fun InboxDialog(branding: Branding, mac: String, onDismiss: () -> Unit, onActive: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val panels = allPanels(branding)
    var type by remember { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var selectedPanel by remember { mutableStateOf(panels.firstOrNull { it.second.isNotBlank() }?.second.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun pickI(p: Triple<String, String, String>) {
        selectedPanel = p.first; error = ""
        if (p.second.isNotBlank()) server = p.second else {
            server = p.third
            scope.launch { runCatching { PanelApi.lookup(p.third) }.onSuccess { (_, sv) -> server = sv }
                .onFailure { error = it.message ?: "Panel bulunamadı." } }
        }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }

    fun saveLocalLogin() {
        if (busy) return
        error = when {
            type == 0 && url.isBlank() -> "M3U Link adresini girin."
            type == 1 && server.isBlank() -> "Panel sunucusunu seçin veya adresini girin."
            type == 1 && username.isBlank() -> "Kullanıcı adını girin."
            type == 1 && password.isBlank() -> "Şifreyi girin."
            else -> ""
        }
        if (error.isNotBlank()) return
        scope.launch {
            busy = true
            runCatching {
                val x = if (type == 0) UrlBuilder.xtreamFromLink(url) else null
                val isXt = type == 1 || x != null
                val activation = Activation(
                    status = "active", name = name.ifBlank { "Abone" },
                    type = if (isXt) "xtream" else "m3u",
                    url = if (!isXt) url.trim() else "",
                    server = if (isXt) UrlBuilder.clean(x?.first ?: server) else "",
                    username = if (isXt) (x?.second ?: username.trim()) else "",
                    password = if (isXt) (x?.third ?: password) else "",
                    panel = if (isXt) panels.firstOrNull { p -> p.second.isNotBlank() && UrlBuilder.clean(p.second) == UrlBuilder.clean(server) }?.first.orEmpty() else ""
                )
                activatePlaylist(ctx, activation)
                onActive()
            }.onFailure { error = it.message ?: "Giriş kaydedilemedi." }
            busy = false
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(color = SheetBg, shape = RoundedCornerShape(20.dp), modifier = Modifier.widthIn(max = 660.dp).fillMaxWidth(.9f).fillMaxHeight(.9f)) {
            Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(branding, 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column { Text("İnbox", fontSize = 28.sp, fontWeight = FontWeight.Bold); Text("Abone girişi", color = Gray2) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("M3U Link", { type = 0; error = "" })
                    ActionButton("Xtream Codes", { type = 1; error = "" })
                }
                BrandedTextField("Abonelik adı (isteğe bağlı)", name, { name = it }, placeholder = "Abone", requester = first)
                if (type == 0) {
                    BrandedTextField("M3U Link", url, { url = it }, placeholder = "https://sunucu/kanallar.m3u")
                } else {
                    if (panels.isNotEmpty()) {
                        Text("Panel seçin", color = Gray2, fontSize = 15.sp)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(panels) { panel ->
                                FocusCard({ pickI(panel) }) {
                                    Column(Modifier.background(if (selectedPanel == panel.first) Cyan.copy(alpha = .3f) else Color.Transparent)
                                        .padding(horizontal = 16.dp, vertical = 12.dp)) {
                                        Text(panel.first, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                    LaunchedEffect(panels, selectedPanel) {
                        if (selectedPanel.isBlank() && server.isBlank()) {
                            panels.firstOrNull { it.second.isNotBlank() }?.let { pickI(it) }
                        }
                    }
                    BrandedTextField("Panel sunucu adresi", server, { server = it; selectedPanel = "" }, placeholder = "https://iptv.sunucu.com:8080")
                    BrandedTextField("Kullanıcı adı", username, { username = it })
                    BrandedTextField("Şifre", password, { password = it }, password = true)
                }
                if (error.isNotBlank()) Text(error, color = Accent)
                Text("Bilgiler bu cihaza kaydedilir; giriş için sunucu doğrulaması yapılmaz.", color = Gray2, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(if (busy) "Kaydediliyor..." else "Giriş Yap", ::saveLocalLogin)
                    ActionButton("Kapat", { if (!busy) onDismiss() })
                }
            }
        }
    }
}

@Composable
private fun ActivationStatus(state: Activation, checking: Boolean, error: String, generation: Int, onRetry: () -> Unit, onExit: () -> Unit, onLogout: () -> Unit, onActive: () -> Unit) {
    Column(Modifier.padding(top = 18.dp)) {
        when (state.status) {
            "suspended", "expired" -> {
                Text(if (state.status == "expired") "Aboneliğinizin süresi doldu." else "Hesabınız askıya alındı.", color = Accent, fontSize = 22.sp)
                if (state.message.isNotBlank()) Text(state.message, modifier = Modifier.padding(vertical = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionButton("Çıkış Yap", onLogout)
                    ActionButton("Tekrar Dene", onRetry)
                }
            }
            else -> {
                val actx = androidx.compose.ui.platform.LocalContext.current
                val linked = remember(state.server, state.username) { Prefs.accounts(actx) }
                    .firstOrNull { it.status == "active" && it.server == state.server && it.username == state.username }
                if (linked != null) {
                    Text("Bu cihaz \"${linked.name.ifBlank { linked.username }}\" hesabına bağlı.", fontSize = 20.sp)
                    ActionButton("Bu hesapla devam et", {
                        activatePlaylist(actx, linked); onActive()
                    }, modifier = Modifier.padding(top = 12.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Ya da aşağıdan / yukarıdaki QR ile yeni bir hesap ekleyin.", color = Gray2, fontSize = 14.sp)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Cyan)
                    Spacer(Modifier.width(12.dp))
                    Text("Aktivasyon bekleniyor...", fontSize = 21.sp)
                }
                if (error.isNotBlank()) Text(error, fontSize = 14.sp, color = Gray2, modifier = Modifier.padding(top = 12.dp))
                ActionButton("Ayarları yenile", onRetry, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

@Composable
internal fun ManualLogin(ctx: Context, onActive: () -> Unit, onAdded: (Activation) -> Unit = {}) {
    var type by remember { mutableStateOf(SourceType.XTREAM) } // manuel girişte önce Xtream + paneller
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var selfPass by remember { mutableStateOf("") }
    var needPass by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(true) }
    var resolved by remember { mutableStateOf("") }
    var panels by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runCatching { PanelApi.list() }.onSuccess { if (it.isNotEmpty()) panels = it } }
    // manuel girişte ilk panel otomatik seçili gelir (kullanıcı isterse değiştirir)
    LaunchedEffect(panels, type) { if (type == SourceType.XTREAM && server.isBlank() && panels.isNotEmpty()) { server = panels.first().first; if (name.isBlank()) name = panels.first().second } }
    // panel adı yazıldıysa (ör. "Germany") koda çevir
    fun byName(x: String) = panels.firstOrNull { it.second.equals(x.trim(), true) }?.first
    // kısa kod girilirse (nokta/eğik çizgi yok) yönetim panelindeki panel kodu aranır
    fun isCode(s: String) = s.isNotBlank() && !s.contains('.') && !s.contains('/') && !s.contains(':')
    LaunchedEffect(server) {
        resolved = ""
        if (isCode(server)) { delay(500); resolved = runCatching { PanelApi.lookup(server).first }.getOrDefault("") }
    }
    LaunchedEffect(Unit) { val (ok, np) = SiteApi.info(); allowed = ok; needPass = np; if (!ok) error = "Kendi liste ekleme yönetici tarafından kapatıldı." }
    Column(Modifier.widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton((if (type == SourceType.M3U) "● " else "") + "M3U", { type = SourceType.M3U })
            ActionButton((if (type == SourceType.XTREAM) "● " else "") + "Xtream", { type = SourceType.XTREAM })
        }
        if (type == SourceType.XTREAM) {
            // paneller hemen karşılansın: seçince sunucu + hesap adı dolar
            if (panels.isNotEmpty()) {
                Text("Paneller", color = Cyan, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                panels.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (code, nm) ->
                            ActionButton((if (server.trim() == code) "● " else "") + code + " · " + nm, { server = code; type = SourceType.XTREAM; name = if (name.isBlank()) nm else name })
                        }
                    }
                }
            }
        }
        BrandedTextField("Hesap adı (opsiyonel)", name, { name = it }, placeholder = "ör. Germany")
        if (type == SourceType.M3U) BrandedTextField("M3U liste adresi", url, { url = it })
        else {
            BrandedTextField("Sunucu adresi veya panel kodu", server, { server = it }, placeholder = "http://sunucu:8080 veya panel kodu")
            BrandedTextField("Kullanıcı adı", user, { user = it })
            BrandedTextField("Şifre", pass, { pass = it }, password = true)
        }
        if (resolved.isNotBlank() && type == SourceType.XTREAM) Text("Panel kodu bulundu → " + resolved, color = Cyan, fontSize = 13.sp)
        if (needPass) BrandedTextField("Liste ekleme şifresi (yöneticiden alın)", selfPass, { selfPass = it }, password = true)
        if (error.isNotBlank()) Text(error, color = Accent)
        ActionButton(if (busy) "Bağlanıyor..." else "Giriş Yap", {
            if (!busy && !allowed) { error = "Kendi liste ekleme yönetici tarafından kapatıldı."; return@ActionButton }
            if (!busy) scope.launch {
                busy = true; error = ""
                try {
                    if (needPass || !allowed) SiteApi.checkPass(selfPass)
                    if (type == SourceType.XTREAM) {
                        byName(server)?.let { server = it }
                        if (isCode(server)) {
                            val s2 = runCatching { PanelApi.lookup(server).second }.getOrNull()
                            if (s2.isNullOrBlank()) throw Exception("\"" + server + "\" paneli bulunamadı. Panellerden seçin ya da sunucu adresini tam yazın (http://ip:8080).")
                            server = s2
                        }
                        if (server.isBlank() || user.isBlank() || pass.isBlank()) throw Exception("Tüm alanları doldurun.")
                        XtreamClient(Playlist(1, name, type, server, user, pass)).authenticate()
                    } else if (url.isBlank()) throw Exception("M3U adresini girin.")
                    val a = Activation(status = "active", name = name.ifBlank { "Test üyeliği" },
                        type = if (type == SourceType.M3U) "m3u" else "xtream", url = url,
                        server = UrlBuilder.clean(server), username = user, password = pass,
                        panel = panels.firstOrNull { it.first.equals(UrlBuilder.clean(server), true) }?.second.orEmpty())
                    activatePlaylist(ctx, a)
                    onAdded(a)
                    onActive()
                } catch (e: Exception) { error = if (e is java.net.UnknownHostException) "Sunucu adresi bulunamadı: " + (e.message ?: "") + " — Panellerden seçin." else (e.message ?: "Giriş başarısız") }
                busy = false
            }
        })
    }
}

/** Normalde kutucuk gibi durur; OK'ye basınca düzenlemeye girer, Bitti / Geri ile çıkar. */
@Composable
fun TapField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, password: Boolean = false,
             requester: FocusRequester? = null) {
    var editing by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    if (!editing) {
        FocusCard({ editing = true }, modifier.fillMaxWidth(), requester, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) {
            androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                androidx.compose.material3.Text(label, color = com.engplayer.app.Gray2, fontSize = 12.sp)
                androidx.compose.material3.Text(value.ifBlank { "—" }, fontSize = 17.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                androidx.compose.material3.Text("OK: değiştir", color = com.engplayer.app.Cyan, fontSize = 11.sp)
            }
        }
    } else {
        androidx.activity.compose.BackHandler { editing = false }
        androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { fr.requestFocus() } }
        BrandedTextField(label, value, onChange, modifier = modifier.focusRequester(fr), password = password)
        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            ActionButton("Bitti", { editing = false })
        }
    }
}
