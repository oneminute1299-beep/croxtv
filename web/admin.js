/* CROX TV · yönetim paneli (framework'süz) */
(function () {
  const API = (window.CROX_API || "").replace(/\/+$/, "");
  const $ = id => document.getElementById(id);
  let TOKEN = localStorage.getItem("crox_admin") || "";
  let panels = [];

  function toast(msg, kind) {
    const t = document.createElement("div");
    t.className = "toast " + (kind || "");
    t.textContent = msg;
    document.body.appendChild(t);
    setTimeout(() => t.remove(), 3600);
  }

  async function api(path, opts = {}) {
    const res = await fetch(API + path, {
      ...opts,
      headers: { "Content-Type": "application/json", "X-Admin-Token": TOKEN, ...(opts.headers || {}) },
    });
    let data = {};
    try { data = await res.json(); } catch (_) {}
    if (res.status === 401) throw new Error("Yetkisiz: yönetici şifresi hatalı");
    if (res.status === 404 && path.startsWith("/api/admin/") === false) return data;
    return data;
  }

  const el = (tag, attrs = {}, ...children) => {
    const e = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (k === "class") e.className = v;
      else if (k === "onclick") e.onclick = v;
      else if (k.startsWith("data-")) e.setAttribute(k, v);
      else if (k in e) e[k] = v;
      else e.setAttribute(k, v);
    }
    for (const c of children.flat()) if (c !== null && c !== undefined) e.append(c.nodeType ? c : document.createTextNode(String(c)));
    return e;
  };

  /* ---------- giriş ---------- */
  async function tryLogin() {
    if (!TOKEN) return showLogin();
    try {
      const r = await fetch(API + "/api/admin/check", { headers: { "X-Admin-Token": TOKEN } });
      if (!r.ok) return showLogin();
      $("login").hidden = true;
      $("app").hidden = false;
      refreshPanels();
      loadMe();
      switchTab(ME.hasLogin === false ? "account" : "devices");
    } catch (e) {
      showLogin();
    }
  }
  function showLogin() {
    $("app").hidden = true;
    $("login").hidden = false;
  }
  $("loginBtn").onclick = async () => {
    const email = $("email").value.trim();
    const password = $("token").value;
    if (!email || !password) return toast("E-posta ve şifre girin", "err");
    try {
      const res = await fetch(API + "/api/admin/login", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password }) });
      const r = await res.json().catch(() => ({}));
      if (r.status !== "ok") return toast(r.message || "E-posta veya şifre hatalı", "err");
      TOKEN = r.token;
      localStorage.setItem("crox_admin", TOKEN);
      $("token").value = "";
      if (r.firstLogin) {
        // İlk giriş: kendi şifresini belirle
        toast("Hoş geldin. Kendi şifreni belirle.", "ok");
        await tryLogin();
        switchTab("account");
        return;
      }
      tryLogin();
    } catch (e) {
      toast("Sunucuya ulaşılamadı", "err");
    }
  };
  $("token").addEventListener("keydown", e => e.key === "Enter" && $("loginBtn").click());
  $("email").addEventListener("keydown", e => e.key === "Enter" && $("loginBtn").click());
  $("logout").onclick = async () => {
    try { await fetch(API + "/api/admin/logout", { method: "POST", headers: { "X-Admin-Token": TOKEN } }); } catch (_) {}
    localStorage.removeItem("crox_admin"); TOKEN = ""; showLogin();
  };
  let ME = {};
  async function loadMe() { ME = (await api("/api/admin/me")) || {}; $("who").textContent = ME.email || ""; $("who").hidden = !ME.email; }

  document.querySelectorAll(".nav button").forEach(b => (b.onclick = () => switchTab(b.dataset.tab)));
  function switchTab(tab) {
    document.querySelectorAll(".nav button").forEach(b => b.classList.toggle("on", b.dataset.tab === tab));
    ["devices", "codes", "panels", "account"].forEach(t => ($("tab-" + t).hidden = t !== tab));
    if (tab === "devices") renderDevices();
    if (tab === "codes") renderCodes();
    if (tab === "panels") renderPanels();
    if (tab === "account") renderAccount();
  }

  async function refreshPanels() {
    panels = (await api("/api/admin/panels")) || [];
  }
  const panelName = id => (panels.find(p => p.id === id) || {}).name || "—";
  const fmt = d => (d ? new Date(d).toLocaleString("tr-TR", { dateStyle: "short", timeStyle: "short" }) : "—");

  /* ---------- modal ---------- */
  function modal(title, bodyNodes, onSave, saveLabel) {
    const root = $("modalRoot");
    root.innerHTML = "";
    const close = () => (root.innerHTML = "");
    const box = el("div", { class: "modal" }, el("h3", {}, title), ...bodyNodes,
      el("div", { class: "actions" },
        el("button", { class: "btn ghost", onclick: close }, "İptal"),
        onSave ? el("button", { class: "btn", onclick: async () => { const ok = await onSave(); if (ok !== false) close(); } }, saveLabel || "Kaydet") : null));
    root.append(el("div", { class: "modal-bg", onclick: e => e.target.classList.contains("modal-bg") && close() }, box));
  }

  function field(label, input) {
    return el("div", { class: "field" }, el("label", {}, label), input);
  }

  /* ---------- cihazlar ---------- */
  async function renderDevices() {
    const sec = $("tab-devices");
    sec.innerHTML = "";
    sec.append(el("div", { class: "head" },
      el("div", {}, el("h1", {}, "Cihazlar"), el("p", { class: "sub" }, "Müşteri siteden gönderdiğinde uygulama kaydı otomatik alır.")),
      el("button", { class: "btn ghost sm", style: "width:auto;padding:0 14px;height:38px", onclick: renderDevices }, "⟳ Yenile")));
    const list = (await api("/api/admin/activations")) || [];
    const wrap = el("div", { class: "table-wrap" });
    if (!list.length) wrap.append(el("div", { class: "empty" }, "Henüz aktivasyon yok."));
    else {
      const t = el("table", {}, el("thead", {}, el("tr", {}, ...["MAC", "Müşteri", "Tip", "Panel / Link", "Kullanıcı", "Kod", "Bitiş", "Son bağlantı", "Durum", ""].map(h => el("th", {}, h)))));
      const tb = el("tbody");
      const codeById = {};
      list.forEach(a => {
        const tag = el("span", { class: "tag " + a.effectiveStatus }, { active: "Aktif", suspended: "Askıda", expired: "Süresi doldu" }[a.effectiveStatus]);
        tb.append(el("tr", {},
          el("td", { class: "mono" }, a.mac),
          el("td", {}, a.customer_name || "—"),
          el("td", {}, a.type === "xtream" ? "Xtream" : "M3U"),
          el("td", { class: "mono trunc", title: a.type === "m3u" ? a.url || "" : "" }, a.type === "xtream" ? panelName(a.panel_id) : a.url || "—"),
          el("td", { class: "mono" }, a.username || "—"),
          el("td", { class: "mono" }, (a.note || "").replace(/^Kod: (\S+).*/, "$1") || "—"),
          el("td", {}, a.expires_at || "Sınırsız"),
          el("td", {}, fmt(a.last_seen_at)),
          el("td", {}, tag),
          el("td", { class: "r" },
            a.status === "active"
              ? el("button", { class: "icon-btn", title: "Askıya al", onclick: async () => { await api("/api/admin/activations/" + a.id, { method: "PATCH", body: JSON.stringify({ status: "suspended" }) }); renderDevices(); } }, "⏸")
              : el("button", { class: "icon-btn", title: "Aktifleştir", onclick: async () => { await api("/api/admin/activations/" + a.id, { method: "PATCH", body: JSON.stringify({ status: "active" }) }); renderDevices(); } }, "▶"),
            el("button", { class: "icon-btn", title: "Bitiş tarihi", onclick: () => editExpiry(a) }, "✎"),
            el("button", { class: "icon-btn", title: "Sil", style: "color:var(--red)", onclick: async () => { if (confirm(a.mac + " kaydı silinsin mi?")) { await api("/api/admin/activations/" + a.id, { method: "DELETE" }); renderDevices(); } } }, "🗑"))));
      });
      t.append(tb);
      wrap.append(t);
    }
    sec.append(wrap);
    void codeById;
  }

  function editExpiry(a) {
    const inp = el("input", { type: "date", value: a.expires_at || "" });
    modal("Bitiş tarihi · " + a.mac, [field("Abonelik bitiş tarihi (boş = sınırsız)", inp)], async () => {
      const r = await api("/api/admin/activations/" + a.id, { method: "PATCH", body: JSON.stringify({ expires: inp.value }) });
      renderDevices();
      return r.ok ? true : false;
    });
  }

  /* ---------- kodlar ---------- */
  async function renderCodes() {
    const sec = $("tab-codes");
    sec.innerHTML = "";
    sec.append(el("div", { class: "head" },
      el("div", {}, el("h1", {}, "Kodlar"),
        el("p", { class: "sub" }, "Bir koda panel + kullanıcı adı + şifre ya da M3U linki bağla. Müşteri kodu girince bilgiler otomatik gelir; koddaki değişiklik kullanan cihazlara yansır.")),
      el("button", { class: "btn", style: "width:auto;padding:0 18px", onclick: () => codeModal(null) }, "+ Kod Oluştur")));
    const list = (await api("/api/admin/codes")) || [];
    const wrap = el("div", { class: "table-wrap" });
    if (!list.length) wrap.append(el("div", { class: "empty" }, 'Henüz kod yok. "Kod Oluştur" ile başlayın (ör. 1122).'));
    else {
      const t = el("table", {}, el("thead", {}, el("tr", {}, ...["Kod", "Açıklama", "Tip", "Panel / Link", "Kullanıcı", "Cihaz", "Durum", ""].map(h => el("th", {}, h)))));
      const tb = el("tbody");
      list.forEach(c => {
        tb.append(el("tr", {},
          el("td", {}, el("button", { class: "code-chip", title: "Kopyala", onclick: () => { navigator.clipboard.writeText(c.code); toast(c.code + " kopyalandı", "ok"); } }, c.code)),
          el("td", {}, c.label || "—"),
          el("td", {}, c.type === "xtream" ? "Xtream" : "M3U"),
          el("td", { class: "mono trunc", title: c.type === "m3u" ? c.url || "" : "" }, c.type === "xtream" ? panelName(c.panel_id) : c.url || "—"),
          el("td", { class: "mono" }, c.type === "xtream" ? c.username || "—" : "—"),
          el("td", {}, c.usedCount),
          el("td", {}, el("span", { style: c.active ? "color:var(--ok)" : "color:var(--muted)" }, c.active ? "Açık" : "Kapalı")),
          el("td", { class: "r" },
            el("button", { class: "icon-btn", title: c.active ? "Kapat" : "Aç", onclick: async () => { await api("/api/admin/codes/" + c.id, { method: "PATCH", body: JSON.stringify({ active: !c.active }) }); renderCodes(); } }, c.active ? "⏸" : "▶"),
            el("button", { class: "icon-btn", title: "Düzenle", onclick: () => codeModal(c) }, "✎"),
            el("button", { class: "icon-btn", title: "Sil", style: "color:var(--red)", onclick: async () => { if (confirm(c.code + " kodu silinsin mi? Kullanan cihazların listesi kapanır.")) { await api("/api/admin/codes/" + c.id, { method: "DELETE" }); renderCodes(); } } }, "🗑"))));
      });
      t.append(tb);
      wrap.append(t);
    }
    sec.append(wrap);
  }

  function codeModal(c) {
    const editing = !!c;
    let type = editing ? c.type : "xtream";
    let panelId = editing ? c.panel_id : panels[0]?.id || null;
    const label = el("input", { type: "text", value: editing ? c.label || "" : "", placeholder: "Ahmet Bey · 1 ay" });
    const codeIn = el("input", { type: "text", class: "mono", placeholder: "1122 (boş = otomatik)" });
    const url = el("input", { type: "text", class: "mono", value: editing ? c.url || "" : "", placeholder: "https://.../liste.m3u" });
    const user = el("input", { type: "text", value: editing ? c.username || "" : "", autocomplete: "off" });
    const pass = el("input", { type: "password", value: "", placeholder: editing ? "Değişmeyecekse boş bırak" : "", autocomplete: "off" });
    const urlBox = el("div", { hidden: !(editing ? c.type === "m3u" : false) }, field("M3U / M3U8 linki", url));
    const chips = el("div", { class: "chips" });
    const panelOf = id => panels.find(x => x.id === id);
    const serverIn = el("input", { type: "text", class: "mono", value: panelOf(panelId)?.server || c?.server || "", placeholder: "http://sunucu-ip:8080", autocomplete: "off" });
    panels.forEach(p => {
      const b = el("button", { type: "button", class: p.id === panelId ? "on" : "", onclick: () => { panelId = p.id; chips.querySelectorAll("button").forEach(x => x.classList.remove("on")); b.classList.add("on"); serverIn.value = p.server; } }, p.name);
      chips.append(b);
    });
    serverIn.addEventListener("input", () => {
      const p = panelOf(panelId);
      if (p && serverIn.value.trim().replace(/\/+$/, "") !== p.server) { panelId = null; chips.querySelectorAll("button").forEach(x => x.classList.remove("on")); }
    });
    const xtBox = el("div", { hidden: type !== "xtream" }, field("Panel", chips),
      field("Sunucu adresi (URL) — panel seçmek yerine doğrudan yazabilirsin", serverIn),
      el("div", { class: "row" }, field("Kullanıcı adı", user), field("Şifre", pass)));
    const tabs = el("div", { class: "tabs" });
    if (!editing) {
      [["xtream", "Xtream Codes"], ["m3u", "M3U Link"]].forEach(([m, l]) => {
        const b = el("button", { type: "button", class: type === m ? "on" : "", onclick: () => { type = m; tabs.querySelectorAll("button").forEach(x => x.classList.remove("on")); b.classList.add("on"); xtBox.hidden = m !== "xtream"; urlBox.hidden = m !== "m3u"; } }, l);
        tabs.append(b);
      });
    }
    const nodes = [field("Kod adı / açıklama", label), tabs, urlBox, xtBox];
    if (!editing) nodes.push(field("Kod", codeIn));
    modal(editing ? "Kodu Düzenle · " + c.code : "Kod Oluştur", nodes, async () => {
      let server;
      if (type === "xtream") {
        server = serverIn.value.trim().replace(/\/+$/, "");
        if (server && !/^https?:\/\//i.test(server)) return toast("Sunucu adresi http:// ile başlamalı", "err");
        const cur = panelOf(panelId);
        if (server && (!cur || cur.server !== server)) {
          // aynı adres varsa onu kullan, yoksa yeni panel oluştur
          const rp = await api("/api/admin/panels", { method: "POST", body: JSON.stringify({ name: label.value.trim() || server.replace(/^https?:\/\//, ""), server }) });
          if (!rp.id) return toast(rp.message || "Panel oluşturulamadı", "err");
          panelId = rp.id;
          await refreshPanels();
        }
      }
      let r;
      if (editing) {
        r = await api("/api/admin/codes/" + c.id, { method: "PATCH", body: JSON.stringify({ label: label.value, url: type === "m3u" ? url.value : undefined, username: type === "xtream" ? user.value || undefined : undefined, password: type === "xtream" ? pass.value || undefined : undefined, panelId: type === "xtream" ? panelId : undefined }) });
      } else if (type === "m3u") {
        r = await api("/api/admin/codes", { method: "POST", body: JSON.stringify({ type: "m3u", label: label.value, url: url.value, code: codeIn.value || undefined }) });
      } else {
        r = await api("/api/admin/codes", { method: "POST", body: JSON.stringify({ type: "xtream", label: label.value, panelId, username: user.value, password: pass.value, code: codeIn.value || undefined }) });
      }
      if (r.ok) { toast(editing ? "Güncellendi" : "Kod oluşturuldu: " + r.code, "ok"); renderCodes(); return true; }
      toast(r.message || "Kaydedilemedi", "err");
      return false;
    });
  }

  /* ---------- paneller ---------- */
  async function renderPanels() {
    const sec = $("tab-panels");
    sec.innerHTML = "";
    sec.append(el("div", { class: "head" },
      el("div", {}, el("h1", {}, "Paneller"), el("p", { class: "sub" }, "Xtream sunucuları. Panel kodu verilen müşteri sitede sadece kullanıcı adı ve şifreyi yazar; sunucu adresi arka planda gelir.")),
      el("button", { class: "btn", style: "width:auto;padding:0 18px", onclick: () => panelModal(null) }, "+ Panel Ekle")));
    const wrap = el("div", { class: "table-wrap" });
    if (!panels.length) wrap.append(el("div", { class: "empty" }, "Henüz panel yok."));
    else {
      const t = el("table", {}, el("thead", {}, el("tr", {}, ...["Ad", "Panel kodu", "Sunucu", "Cihaz", "Durum", ""].map(h => el("th", {}, h)))));
      const tb = el("tbody");
      panels.forEach(p => {
        tb.append(el("tr", {},
          el("td", { style: "font-weight:700" }, p.name),
          el("td", {}, p.panel_code ? el("button", { class: "code-chip", title: "Kopyala", onclick: () => { navigator.clipboard.writeText(p.panel_code); toast(p.panel_code + " kopyalandı", "ok"); } }, p.panel_code) : el("span", { style: "color:var(--muted)" }, "—")),
          el("td", { class: "mono" }, p.server),
          el("td", {}, el("b", {}, p.usedCount || 0)),
          el("td", {}, el("span", { style: p.active ? "color:var(--ok)" : "color:var(--muted)" }, p.active ? "Aktif" : "Kapalı")),
          el("td", { class: "r" },
            el("button", { class: "btn", style: "width:auto;padding:0 10px;margin-left:4px", title: p.active ? "Bu paneli geçici olarak kapat (cihazlar etkilenmez, silinmez)" : "Paneli tekrar aç", onclick: async () => {
                if (p.active && !confirm(p.name + " paneli kapatılsın mı? Panel kapalıyken bu panel koduyla yeni giriş yapılamaz; mevcut cihazlar etkilenmez.")) return;
                await api("/api/admin/panels/" + p.id, { method: "PATCH", body: JSON.stringify({ active: !p.active ? 1 : 0 }) }); await refreshPanels(); renderPanels(); toast(p.active ? "Panel kapatıldı" : "Panel açıldı", "ok"); } }, p.active ? "⏸ Kapat" : "▶ Aç"),
            el("button", { class: "btn", style: "width:auto;padding:0 10px;margin-left:4px", title: "Ad, kod ve sunucu adresini değiştir", onclick: () => panelModal(p) }, "✎ Düzenle"),
            el("button", { class: "btn", style: "width:auto;padding:0 10px;margin-left:4px;background:var(--red)", title: "Kalıcı olarak sil", onclick: async () => { if (confirm(p.name + " paneli kalıcı olarak silinsin mi? Bu işlem geri alınamaz.")) { await api("/api/admin/panels/" + p.id, { method: "DELETE" }); await refreshPanels(); renderPanels(); toast("Panel silindi", "ok"); } } }, "🗑 Sil"))));
      });
      t.append(tb);
      wrap.append(t);
    }
    sec.append(wrap);
  }

  function panelModal(p) {
    const name = el("input", { type: "text", value: p?.name || "", placeholder: "Panel 1" });
    const server = el("input", { type: "text", class: "mono", value: p?.server || "", placeholder: "http://sunucu-ip:8080" });
    const pcode = el("input", { type: "text", class: "mono", value: p?.panel_code || "", placeholder: "Örn. P1" });
    modal(p ? "Paneli Düzenle" : "Yeni Panel", [field("Panel adı", name), field("Panel kodu (müşteriye verilir; sadece kullanıcı adı/şifre girer)", pcode), field("Sunucu adresi", server),
      el("small", { style: "color:var(--muted)" }, "Sunucu adresini değiştirdiğinizde bu panele bağlı tüm cihazlar uygulama açılışında yeni adrese otomatik geçer.")], async () => {
      const r = p
        ? await api("/api/admin/panels/" + p.id, { method: "PATCH", body: JSON.stringify({ name: name.value, server: server.value, panelCode: pcode.value }) })
        : await api("/api/admin/panels", { method: "POST", body: JSON.stringify({ name: name.value, server: server.value, panelCode: pcode.value || undefined }) });
      if (r.ok || r.id) { await refreshPanels(); renderPanels(); return true; }
      toast(r.message || "Kaydedilemedi", "err");
      return false;
    });
  }

  /* ---------- hesap ---------- */
  function renderAccount() {
    const sec = $("tab-account");
    sec.innerHTML = "";
    const email = el("input", { type: "email", value: ME.email || "", placeholder: "ornek@gmail.com", autocomplete: "username" });
    const p1 = el("input", { type: "password", placeholder: "En az 6 karakter", autocomplete: "new-password" });
    const p2 = el("input", { type: "password", placeholder: "Şifreyi tekrar yaz", autocomplete: "new-password" });
    sec.append(el("div", { class: "head" },
      el("div", {}, el("h1", {}, "Hesap"), el("p", { class: "sub" }, ME.hasLogin === false ? "Kendi e-postanı ve şifreni belirle. Bundan sonra yönetim paneline bunlarla gireceksin." : "Yönetici e-postasını ve şifresini değiştir."))));
    const box = el("div", { class: "card", style: "max-width:460px;margin:0" },
      field("E-posta", email), field("Yeni şifre", p1), field("Yeni şifre (tekrar)", p2),
      el("button", { class: "btn", onclick: async () => {
        if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.value.trim())) return toast("Geçerli bir e-posta girin", "err");
        if (p1.value.length < 6) return toast("Şifre en az 6 karakter olmalı", "err");
        if (p1.value !== p2.value) return toast("Şifreler aynı değil", "err");
        const r = await api("/api/admin/account", { method: "POST", body: JSON.stringify({ email: email.value, password: p1.value }) });
        if (r.ok) { toast("Kaydedildi. Artık bu e-posta ve şifreyle girebilirsin.", "ok"); p1.value = ""; p2.value = ""; await loadMe(); renderAccount(); }
        else toast(r.message || "Kaydedilemedi", "err");
      } }, "Kaydet"));
    sec.append(box);

    // kendi liste ekleme (M3U/Xtream) ayarı
    const allow = el("input", { type: "checkbox" });
    const spass = el("input", { type: "text", class: "mono", placeholder: "Boş = şifresiz" });
    const box2 = el("div", { class: "card", style: "max-width:460px;margin:20px 0 0" },
      el("h3", { style: "margin:0 0 6px" }, "Kendi liste ekleme"),
      el("p", { class: "sub", style: "margin:0 0 12px" }, "Müşterilerin QR / MAC ile siteden ya da uygulamadan kendi M3U / Xtream listelerini ekleyebilmesi. Panel kodu ve aktivasyon kodu etkilenmez."),
      field("İzin ver", allow), field("Liste ekleme şifresi", spass),
      el("button", { class: "btn", onclick: async () => {
        const r = await api("/api/admin/settings", { method: "PATCH", body: JSON.stringify({ selfInstall: allow.checked, selfPass: spass.value }) });
        if (r.ok) toast("Liste ekleme ayarı kaydedildi", "ok"); else toast(r.message || "Kaydedilemedi", "err");
      } }, "Kaydet"));
    sec.append(box2);
    api("/api/admin/settings").then(st => { allow.checked = st.selfInstall !== false; spass.value = st.selfPass || ""; });

    // iletişim bilgileri: müşterinin QR ile girdiği sayfanın altında görünür
    const cMail = el("input", { type: "email", placeholder: "ornek@crox.tv" });
    const cTel = el("input", { type: "tel", placeholder: "0555 000 00 00" });
    const cWa = el("input", { type: "tel", placeholder: "905550000000" });
    const cMsg = el("input", { type: "text", placeholder: "Örn: Teknik destek 7/24" });
    const box3 = el("div", { class: "card", style: "max-width:460px;margin:20px 0 0" },
      el("h3", { style: "margin:0 0 6px" }, "İletişim bilgileri"),
      el("p", { class: "sub", style: "margin:0 0 12px" }, "Bu bilgiler müşterilerin QR / MAC ile liste eklediği sayfanın altında görünür. Boş bırakılan alan gösterilmez."),
      field("E-posta", cMail), field("Telefon", cTel), field("WhatsApp numarası", cWa), field("Kısa mesaj", cMsg),
      el("button", { class: "btn", onclick: async () => {
        const r = await api("/api/admin/settings", { method: "PATCH", body: JSON.stringify({ contactEmail: cMail.value, contactPhone: cTel.value, contactWhats: cWa.value, contactMsg: cMsg.value }) });
        if (r.ok) toast("İletişim bilgileri kaydedildi", "ok"); else toast(r.message || "Kaydedilemedi", "err");
      } }, "Kaydet"));
    sec.append(box3);
    api("/api/admin/settings").then(st => { cMail.value = st.contactEmail || ""; cTel.value = st.contactPhone || ""; cWa.value = st.contactWhats || ""; cMsg.value = st.contactMsg || ""; });
  }

  tryLogin();
})();
