/* CROX TV · müşteri aktivasyon mantığı (framework'süz) */
(function () {
  const API = (window.CROX_API || "").replace(/\/+$/, "");
  const $ = id => document.getElementById(id);
  const qs = new URLSearchParams(location.search);

  const state = { mode: "xtream", panelId: null, applied: null };

  function toast(msg, kind) {
    const t = document.createElement("div");
    t.className = "toast " + (kind || "");
    t.textContent = msg;
    document.body.appendChild(t);
    setTimeout(() => t.remove(), 3800);
  }

  async function api(path, opts) {
    const res = await fetch(API + path, {
      headers: { "Content-Type": "application/json" },
      ...opts,
    });
    let data = {};
    try { data = await res.json(); } catch (_) {}
    if (!res.ok && data.status !== "error") data = { status: "error", message: "Sunucu hatası (" + res.status + ")" };
    return data;
  }

  function normMac(v) {
    const hex = String(v).replace(/[^0-9a-fA-F]/g, "").toUpperCase().slice(0, 12);
    const parts = hex.match(/.{1,2}/g);
    return parts ? parts.join(":") : "";
  }

  function xtreamFromLink(u) {
    try {
      const url = new URL(u);
      if (!/\/get\.php$/i.test(url.pathname)) return null;
      const username = url.searchParams.get("username"), password = url.searchParams.get("password");
      return username && password ? { server: url.origin, username, password } : null;
    } catch (_) { return null; }
  }

  $("url").addEventListener("change", () => {
    const x = xtreamFromLink($("url").value.trim());
    if (x) toast("Bu bir Xtream panel linki. Giriş yapılırken panel olarak otomatik açılacak.", "ok");
  });
  $("mac").value = normMac(qs.get("mac") || "");
  // liste ekleme ayarı: yönetici kapattıysa formu gizle, şifre koyduysa şifre alanı göster
  api("/api/site").then(site => {
    if (site.selfInstall === false) { $("selfLock").hidden = false; $("formCard").querySelector("form").hidden = true; }
    if (site.needPass) $("selfPassBox").hidden = false;
    // yöneticinin girdiği iletişim bilgileri
    const ct = site.contact || {};
    const digits = s => (s || "").replace(/[^0-9]/g, "");
    let any = false;
    if (ct.message) { $("contactMsg").textContent = ct.message; } else { $("contactMsg").remove(); }
    if (ct.email) { const a = $("cMail"); a.href = "mailto:" + ct.email; a.textContent = "✉ " + ct.email; a.hidden = false; any = true; }
    if (ct.phone) { const a = $("cTel"); a.href = "tel:" + (ct.phone.startsWith("+") ? "+" : "") + digits(ct.phone); a.textContent = "☎ " + ct.phone; a.hidden = false; any = true; }
    if (digits(ct.whatsapp)) { const a = $("cWa"); a.href = "https://wa.me/" + digits(ct.whatsapp); a.textContent = "WhatsApp: " + ct.whatsapp; a.hidden = false; any = true; }
    if (any || ct.message) $("contactBox").hidden = false;
  });
  // QR ile gelindiyse (MAC hazır) doğrudan liste eklemeye geç
  if (qs.get("mac")) { setMode("m3u"); setTimeout(() => $("url").focus(), 300); }
  $("mac").addEventListener("input", e => (e.target.value = normMac(e.target.value)));
  $("delMac").addEventListener("input", e => (e.target.value = normMac(e.target.value)));
  $("code").addEventListener("input", () => { state.applied = null; $("codeFound").hidden = true; });

  // mod sekmeleri
  document.querySelectorAll(".tabs button").forEach(b => {
    b.addEventListener("click", () => setMode(b.dataset.mode));
  });
  function setMode(mode) {
    state.mode = mode;
    document.querySelectorAll(".tabs button").forEach(b => b.classList.toggle("on", b.dataset.mode === mode));
    $("xtreamBox").hidden = mode !== "xtream";
    $("m3uBox").hidden = mode !== "m3u";
  }

  // paneller
  let panels = [];
  api("/api/panels").then(list => {
    panels = Array.isArray(list) ? list : [];
    const box = $("panels");
    box.innerHTML = "";
    if (!panels.length) { box.innerHTML = '<small style="color:var(--warn)">Henüz panel tanımlanmamış.</small>'; return; }
    state.panelId = panels[0].id;
    panels.forEach((p, i) => {
      const b = document.createElement("button");
      b.type = "button";
      b.textContent = p.name;
      b.title = p.name;
      if (i === 0) b.classList.add("on");
      b.onclick = () => {
        state.panelId = p.id;
        box.querySelectorAll("button").forEach(x => x.classList.remove("on"));
        b.classList.add("on");
      };
      box.appendChild(b);
    });
  }).catch(() => toast("Paneller yüklenemedi", "err"));

  // kod / panel kodu yazılınca otomatik algıla (düğme yok)
  function applyCode(r) {
    state.applied = r;
    setMode(r.type);
    if (r.type === "xtream") {
      $("user").value = r.username || "";
      $("pass").value = r.password || "";
      if (r.needsLogin || r.username) {
        $("panelPick").hidden = true;
        $("panelFound").hidden = false;
        $("panelFound").innerHTML = "";
        const pb = document.createElement("b");
        pb.className = "code";
        pb.textContent = r.panel || "Panel";
        $("panelFound").appendChild(pb);
        $("panelFound").appendChild(document.createTextNode(" panel bağlandı · kullanıcı adı ve şifreyi girin."));
      }
      if (r.panel && panels.length) {
        const p = panels.find(x => x.name === r.panel);
        if (p) {
          state.panelId = p.id;
          $("panels").querySelectorAll("button").forEach(x => x.classList.toggle("on", x.textContent === p.name));
        }
      }
      if (r.needsLogin) $("user").focus();
    } else {
      $("url").value = r.url || "";
    }
    const box = $("codeFound");
    box.hidden = false;
    box.innerHTML = "";
    const b = document.createElement("b");
    b.className = "code";
    b.textContent = r.code;
    box.appendChild(b);
    box.appendChild(document.createTextNode((r.label ? r.label + " · " : "") + "Giriş bilgileri aşağıya otomatik geldi."));
  }
  let codeTimer = 0, lastCode = "";
  async function autoCode() {
    const code = $("code").value.trim();
    if (code === lastCode) return;
    lastCode = code;
    if (code.length < 2) return;
    const r = await api("/api/code/" + encodeURIComponent(code));
    if ($("code").value.trim() !== code) return; // kullanıcı yazmaya devam etti
    if (r.status !== "ok") {
      state.applied = null;
      $("codeFound").hidden = true;
      return toast(r.message || "Kod bulunamadı", "err");
    }
    applyCode(r);
  }
  $("code").addEventListener("input", () => { lastCode = ""; clearTimeout(codeTimer); codeTimer = setTimeout(autoCode, 450); });

  // panel kodu → sunucu arka planda gelir, müşteri sadece kullanıcı adı/şifre yazar
  async function autoPanel() {
    const pc = $("panelCode").value.trim();
    if (!pc) return;
    const r = await api("/api/panel/" + encodeURIComponent(pc));
    if ($("panelCode").value.trim() !== pc) return;
    if (r.status !== "ok") { state.panelCode = null; return toast(r.message || "Panel kodu bulunamadı", "err"); }
    setMode("xtream");
    state.panelId = r.id;
    state.panelCode = pc;
    $("panelPick").hidden = true;
    const box = $("panelFound");
    box.hidden = false;
    box.innerHTML = "";
    const b = document.createElement("b");
    b.className = "code";
    b.textContent = r.name;
    box.appendChild(b);
    box.appendChild(document.createTextNode(" panel bağlandı · kendi kullanıcı adı ve şifreni yaz."));
    if (r.server) {
      const sm = document.createElement("div");
      sm.className = "mono";
      sm.style.cssText = "margin-top:6px;font-size:12px;opacity:.75;word-break:break-all";
      sm.textContent = "Sunucu: " + r.server;
      box.appendChild(sm);
    }
    $("user").focus();
  }
  let panelTimer = 0;
  $("panelCode").addEventListener("input", () => {
    clearTimeout(panelTimer);
    if (!state.panelCode) { $("panelFound").hidden = true; $("panelPick").hidden = false; }
    panelTimer = setTimeout(autoPanel, 450);
  });

  // gönder
  $("form").addEventListener("submit", async ev => {
    ev.preventDefault();
    const mac = $("mac").value;
    const name = $("name").value.trim();
    if (mac.length !== 17) return toast("MAC adresini tam yazın (AA:BB:CC:DD:EE:FF)", "err");
    if (name.length < 2) return toast("Ad soyad girin", "err");

    if (!$("code").value.trim() ? false : ($("code").value.trim() !== lastCode || !state.applied)) {
      const c = await api("/api/code/" + encodeURIComponent($("code").value.trim()));
      if (c.status === "ok") { lastCode = $("code").value.trim(); applyCode(c); } else state.applied = null;
    }
    if ($("panelCode").value.trim() && !state.panelCode) {
      const p = await api("/api/panel/" + encodeURIComponent($("panelCode").value.trim()));
      if (p.status === "ok") { state.panelCode = $("panelCode").value.trim(); state.panelId = p.id; setMode("xtream"); $("panelPick").hidden = true; }
    }
    const body = { mac, name };
    if (!$("selfPassBox").hidden) body.pass = $("selfPass").value;
    if (state.mode === "xtream") {
      if (!state.panelId && !state.applied && !state.panelCode) return toast("Panel seçin veya panel kodu girin", "err");
      body.username = $("user").value.trim();
      body.password = $("pass").value;
      if (!body.username || !body.password) return toast("Kullanıcı adı ve şifre girin", "err");
    } else {
      body.url = $("url").value.trim();
      if (!/^https?:\/\//i.test(body.url)) return toast("Geçerli bir M3U / M3U8 linki girin", "err");
      const x = xtreamFromLink(body.url);
      if (x) { // get.php?username=...&password=... → panel olarak aç
        state.mode = "xtream";
        Object.assign(body, { type: "xtream", server: x.server, username: x.username, password: x.password });
        delete body.url; delete body.panelId;
      }
    }

    const btn = $("submit");
    btn.disabled = true;
    let r;
    if (state.applied) {
      r = await api("/api/code/activate", { method: "POST", body: JSON.stringify({ code: state.applied.code, mac, name, username: body.username, password: body.password }) });
    } else {
      r = await api("/api/activate", { method: "POST", body: JSON.stringify({ ...body, type: state.mode, panelId: state.panelId }) });
    }
    btn.disabled = false;
    if (r.status !== "ok") return toast(r.message || "Gönderilemedi", "err");
    $("formCard").querySelector("form").hidden = true;
    $("doneMac").textContent = mac;
    $("success").hidden = false;
  });

  $("again").addEventListener("click", () => {
    $("formCard").querySelector("form").hidden = false;
    $("success").hidden = true;
    $("code").value = "";
    $("codeFound").hidden = true;
    state.applied = null; lastCode = "";
    $("user").value = "";
    $("pass").value = "";
    $("url").value = "";
    $("panelCode").value = "";
    $("panelFound").hidden = true;
    $("panelPick").hidden = false;
    state.panelCode = null;
    $("mac").value = "";
    $("name").value = "";
    window.scrollTo({ top: 0, behavior: "smooth" });
  });

  // cihaz sil
  $("del").addEventListener("click", async () => {
    const mac = $("delMac").value;
    if (mac.length !== 17) return toast("MAC adresini tam yazın", "err");
    if (!confirm(mac + " cihaz kaydı silinsin mi?")) return;
    const r = await api("/api/remove", { method: "POST", body: JSON.stringify({ mac }) });
    if (r.status === "ok") { toast("Cihaz kaydı silindi", "ok"); $("delMac").value = ""; }
    else toast(r.message || "Silinemedi", "err");
  });
})();
