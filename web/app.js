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

  $("mac").value = normMac(qs.get("mac") || "");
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

  // kod kontrolü
  $("checkCode").addEventListener("click", async () => {
    const code = $("code").value.trim();
    if (code.length < 2) return toast("Kod girin", "err");
    const btn = $("checkCode");
    btn.disabled = true;
    const r = await api("/api/code/" + encodeURIComponent(code));
    btn.disabled = false;
    if (r.status !== "ok") {
      state.applied = null;
      $("codeFound").hidden = true;
      return toast(r.message || "Kod bulunamadı", "err");
    }
    state.applied = r;
    setMode(r.type);
    if (r.type === "xtream") {
      $("user").value = r.username || "";
      $("pass").value = r.password || "";
      if (r.panel && panels.length) {
        const p = panels.find(x => x.name === r.panel);
        if (p) {
          state.panelId = p.id;
          $("panels").querySelectorAll("button").forEach(x => x.classList.toggle("on", x.textContent === p.name));
        }
      }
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
  });

  // gönder
  $("form").addEventListener("submit", async ev => {
    ev.preventDefault();
    const mac = $("mac").value;
    const name = $("name").value.trim();
    if (mac.length !== 17) return toast("MAC adresini tam yazın (AA:BB:CC:DD:EE:FF)", "err");
    if (name.length < 2) return toast("Ad soyad girin", "err");

    const body = { mac, name };
    if (state.mode === "xtream") {
      if (!state.panelId && !state.applied) return toast("Panel seçin", "err");
      body.username = $("user").value.trim();
      body.password = $("pass").value;
      if (!body.username || !body.password) return toast("Kullanıcı adı ve şifre girin", "err");
    } else {
      body.url = $("url").value.trim();
      if (!/^https?:\/\//i.test(body.url)) return toast("Geçerli bir M3U / M3U8 linki girin", "err");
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
    state.applied = null;
    $("user").value = "";
    $("pass").value = "";
    $("url").value = "";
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
