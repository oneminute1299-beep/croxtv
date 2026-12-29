/**
 * CROX TV · Cloudflare Worker + D1 API
 *
 * Herkese açık (uygulama ve müşteri sitesi):
 *   GET  /api/health
 *   GET  /api/branding
 *   GET  /api/device/:mac
 *   GET  /api/code/:code
 *   POST /api/code/activate   { code, mac, name, username?, password? }
 *   GET  /api/panels
 *   GET  /api/panel/:panelCode    → panel sunucusu (müşteri sadece kullanıcı adı/şifre girer)
 *   POST /api/activate        { mac, name, type, panelId, url?, username?, password?, expires? }
 *   POST /api/remove          { mac }
 *
 * Yönetici (X-Admin-Token başlığı ADMIN_TOKEN ile eşleşmeli):
 *   GET/POST /api/admin/panels , PATCH/DELETE /api/admin/panels/:id
 *   GET/POST /api/admin/codes  , PATCH/DELETE /api/admin/codes/:id
 *   GET      /api/admin/activations , PATCH/DELETE /api/admin/activations/:id
 */

export interface Env {
  DB: D1Database;
  ALLOW_ORIGIN?: string;
  APP_NAME?: string;
  SITE_URL?: string;
  LOGO_PATH?: string;
  BACKGROUND_PATH?: string;
  ADMIN_TOKEN?: string;
}

type Row = Record<string, any>;

/* ---------------- yardımcılar ---------------- */

function cors(env: Env): Record<string, string> {
  return {
    "Access-Control-Allow-Origin": env.ALLOW_ORIGIN || "*",
    "Access-Control-Allow-Methods": "GET, POST, PATCH, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, X-Admin-Token",
    "Access-Control-Max-Age": "86400",
  };
}

function json(env: Env, data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...cors(env) },
  });
}

function normalizeMac(input: string): string | null {
  const hex = String(input || "").replace(/[^0-9a-fA-F]/g, "").toUpperCase();
  if (hex.length !== 12) return null;
  return hex.match(/.{2}/g)!.join(":");
}

const isDate = (s: string) => /^\d{4}-\d{2}-\d{2}$/.test(s);

function effectiveStatus(a: Row): "active" | "suspended" | "expired" {
  if (a.status === "suspended") return "suspended";
  if (a.expires_at) {
    const end = new Date(`${a.expires_at}T23:59:59Z`).getTime();
    if (Date.now() > end) return "expired";
  }
  return "active";
}

const now = () => new Date().toISOString();

async function isAdmin(req: Request, env: Env): Promise<boolean> {
  const token = req.headers.get("X-Admin-Token") || "";
  if (!env.ADMIN_TOKEN || !token) return false;
  // sabit zamanlı karşılaştırma
  const a = new TextEncoder().encode(token);
  const b = new TextEncoder().encode(env.ADMIN_TOKEN);
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

async function first<T = Row>(stmt: D1PreparedStatement): Promise<T | null> {
  return (await stmt.first<T>()) ?? null;
}

async function all<T = Row>(stmt: D1PreparedStatement): Promise<T[]> {
  const r = await stmt.all<T>();
  return r.results || [];
}

async function getPanel(env: Env, id: number | null | undefined) {
  if (!id) return null;
  return first<Row>(env.DB.prepare("SELECT * FROM panels WHERE id = ?").bind(id));
}

/* ---------------- kodlar ---------------- */

type Resolution =
  | { ok: false; message: string }
  | { ok: true; code: Row; needsLogin: boolean; server: string; panelName: string };

async function resolveCode(env: Env, codeInput: string): Promise<Resolution> {
  const code = String(codeInput || "").trim();
  if (!code) return { ok: false, message: "Kod girin." };
  const c = await first(env.DB.prepare("SELECT * FROM codes WHERE code = ?").bind(code));
  if (!c) return { ok: false, message: "Kod bulunamadı. Kodu kontrol edin." };
  if (!c.active) return { ok: false, message: "Bu kod devre dışı bırakılmış." };
  const panel = await getPanel(env, c.panel_id);
  const server = c.server || panel?.server || "";
  if (c.type === "xtream" && !server) return { ok: false, message: "Kodun bağlı olduğu panel bulunamadı." };
  if (c.type === "m3u" && !c.url) return { ok: false, message: "Kodun bir M3U linki yok." };
  const needsLogin = c.type === "xtream" && (!c.username || !c.password);
  return { ok: true, code: c, needsLogin, server, panelName: panel?.name || "" };
}

async function upsertActivation(env: Env, mac: string, d: Row) {
  const existing = await first<Row>(env.DB.prepare("SELECT * FROM activations WHERE mac = ?").bind(mac));
  if (existing) {
    await env.DB
      .prepare(
        `UPDATE activations SET customer_name=?, type=?, url=?, server=?, username=?, password=?, panel_id=?,
         code_id=?, status='active', expires_at=?, note=?, updated_at=? WHERE id=?`
      )
      .bind(d.customer_name, d.type, d.url, d.server, d.username, d.password, d.panel_id, d.code_id, d.expires_at, d.note, now(), existing.id)
      .run();
  } else {
    await env.DB
      .prepare(
        `INSERT INTO activations (mac, customer_name, type, url, server, username, password, panel_id, code_id, status, expires_at, note, created_at, updated_at)
         VALUES (?,?,?,?,?,?,?,?,?,'active',?,?,?,?)`
      )
      .bind(mac, d.customer_name, d.type, d.url, d.server, d.username, d.password, d.panel_id, d.code_id, d.expires_at, d.note, now(), now())
      .run();
  }
}

async function activateByCode(env: Env, p: { code: string; mac: string; name: string; username?: string; password?: string }) {
  const r = await resolveCode(env, p.code);
  if (!r.ok) return r;
  const c = r.code;
  let username: string | null = null;
  let password: string | null = null;
  if (c.type === "xtream") {
    username = String(c.username || p.username || "").trim() || null;
    password = c.password || p.password || null;
    if (!username || !password) return { ok: false as const, message: "Kullanıcı adı ve şifre gerekli." };
  }
  const existing = await first<Row>(env.DB.prepare("SELECT * FROM activations WHERE mac = ?").bind(p.mac));
  const expires = existing && existing.code_id === c.id ? existing.expires_at : null;
  await upsertActivation(env, p.mac, {
    customer_name: p.name || "Misafir",
    type: c.type,
    url: c.type === "m3u" ? c.url : null,
    server: c.type === "xtream" ? r.server : null,
    username,
    password,
    panel_id: c.panel_id || null,
    code_id: c.id,
    expires_at: expires,
    note: c.label ? `Kod: ${c.code} (${c.label})` : `Kod: ${c.code}`,
  });
  return { ok: true as const, mac: p.mac, type: c.type as string };
}

/* ---------------- kod üretme ---------------- */

async function generateCode(env: Env): Promise<string> {
  for (let i = 0; i < 300; i++) {
    const c = String(Math.floor(1000 + Math.random() * 9000));
    if (!(await first(env.DB.prepare("SELECT id FROM codes WHERE code = ?").bind(c)))) return c;
  }
  for (let n = 10000; n < 100000; n++) {
    const c = String(n);
    if (!(await first(env.DB.prepare("SELECT id FROM codes WHERE code = ?").bind(c)))) return c;
  }
  throw new Error("Kod üretilemedi");
}

/* ---------------- ana yönlendirici ---------------- */

export default {
  async fetch(req: Request, env: Env): Promise<Response> {
    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const m = req.method;

    if (m === "OPTIONS") return new Response(null, { status: 204, headers: cors(env) });

    try {
      /* ---------- herkese açık ---------- */
      let match: RegExpMatchArray | null = null;
      if (path === "/api/health") return json(env, { ok: true });

      if (path === "/api/branding") {
        const site = (env.SITE_URL || "").replace(/\/+$/, "");
        const panels = await all(env.DB.prepare("SELECT name, server FROM panels WHERE active = 1 ORDER BY sort_order, id"));
        return json(env, {
          app_name: env.APP_NAME || "CROX TV",
          logo_url: site + (env.LOGO_PATH || "/img/logo.png"),
          background_url: site + (env.BACKGROUND_PATH || "/img/bg.jpg"),
          panels,
        });
      }

      if (path === "/api/panels") {
        return json(env, await all(env.DB.prepare("SELECT id, name FROM panels WHERE active = 1 ORDER BY sort_order, id")));
      }

      match = path.match(/^\/api\/panel\/([^/]+)$/);
      if (match && m === "GET") {
        const pc = decodeURIComponent(match[1]).trim();
        const p = await first<Row>(env.DB.prepare("SELECT * FROM panels WHERE panel_code = ? AND active = 1").bind(pc));
        if (!p) return json(env, { status: "error", message: "Panel kodu bulunamadı." }, 404);
        return json(env, { status: "ok", id: p.id, name: p.name, server: p.server });
      }

      match = path.match(/^\/api\/device\/([^/]+)$/);
      if (match && m === "GET") {
        const mac = normalizeMac(decodeURIComponent(match[1]));
        if (!mac) return json(env, { status: "error", message: "Geçersiz MAC adresi" }, 400);
        const a = await first<Row>(env.DB.prepare("SELECT * FROM activations WHERE mac = ?").bind(mac));
        if (!a) return json(env, { status: "pending" });
        const status = effectiveStatus(a);
        if (status === "suspended")
          return json(env, { status: "suspended", message: "Aboneliğiniz askıya alınmış. Lütfen satıcınızla iletişime geçin." });
        if (status === "expired")
          return json(env, { status: "expired", message: "Abonelik süreniz dolmuş. Lütfen yenileme yapın." });

        let code: Row | null = null;
        if (a.code_id) {
          code = await first(env.DB.prepare("SELECT * FROM codes WHERE id = ?").bind(a.code_id));
          if (!code) return json(env, { status: "suspended", message: "Kullanıldığınız kod kapatılmış. Lütfen satıcınızla iletişime geçin." });
          if (!code.active) return json(env, { status: "suspended", message: "Kullanıldığınız kod devre dışı bırakılmış." });
        }
        const panelId = code?.panel_id ?? a.panel_id;
        const panel = await getPanel(env, panelId);
        env.DB.prepare("UPDATE activations SET last_seen_at = ? WHERE id = ?").bind(now(), a.id).run().catch(() => {});
        return json(env, {
          status: "active",
          mac,
          name: a.customer_name || "Misafir",
          type: code?.type ?? a.type,
          url: (code?.type === "m3u" ? code.url : a.url) || "",
          server: (code?.type === "xtream" ? code.server || panel?.server : a.server) || panel?.server || "",
          username: code?.username || a.username || "",
          password: code?.password || a.password || "",
          code: code?.code || "",
          panel: panel?.name || "",
          expires: a.expires_at || "",
        });
      }

      match = path.match(/^\/api\/code\/([^/]+)$/);
      if (match && m === "GET") {
        const r = await resolveCode(env, decodeURIComponent(match[1]));
        if (!r.ok) return json(env, { status: "error", message: r.message }, 404);
        return json(env, {
          status: "ok",
          code: r.code.code,
          label: r.code.label || "",
          type: r.code.type,
          needsLogin: r.needsLogin,
          panel: r.panelName,
          server: r.server,
          username: r.code.username || "",
          password: r.code.password || "",
          url: r.code.type === "m3u" ? r.code.url || "" : "",
        });
      }

      if (path === "/api/code/activate" && m === "POST") {
        const body = (await req.json().catch(() => ({}))) as Row;
        const mac = normalizeMac(body.mac);
        if (!mac) return json(env, { status: "error", message: "Geçersiz MAC adresi" }, 400);
        const name = String(body.name || "").trim().slice(0, 200) || "Misafir";
        const r = await activateByCode(env, {
          code: String(body.code || ""),
          mac,
          name,
          username: body.username ? String(body.username) : undefined,
          password: body.password ? String(body.password) : undefined,
        });
        if (!r.ok) return json(env, { status: "error", message: r.message }, 400);
        return json(env, { status: "ok", mac: r.mac, type: r.type });
      }

      if (path === "/api/activate" && m === "POST") {
        const b = (await req.json().catch(() => ({}))) as Row;
        const mac = normalizeMac(b.mac);
        const name = String(b.name || "").trim();
        const type = b.type === "xtream" ? "xtream" : b.type === "m3u" ? "m3u" : null;
        if (!mac) return json(env, { status: "error", message: "Geçersiz MAC adresi" }, 400);
        if (name.length < 2) return json(env, { status: "error", message: "Ad en az 2 karakter olmalı" }, 400);
        if (!type) return json(env, { status: "error", message: "Tip seçin" }, 400);
        const expires = typeof b.expires === "string" && isDate(b.expires) ? b.expires : null;
        const panel = await getPanel(env, Number(b.panelId) || null);
        if (type === "m3u") {
          if (!/^https?:\/\//i.test(String(b.url || ""))) return json(env, { status: "error", message: "Geçerli bir M3U linki girin" }, 400);
        } else {
          if (!panel) return json(env, { status: "error", message: "Panel seçin" }, 400);
          if (!b.username || !b.password) return json(env, { status: "error", message: "Kullanıcı adı ve şifre girin" }, 400);
        }
        const existing = await first<Row>(env.DB.prepare("SELECT * FROM activations WHERE mac = ?").bind(mac));
        await upsertActivation(env, mac, {
          customer_name: name,
          type,
          url: type === "m3u" ? b.url : null,
          server: type === "xtream" ? panel!.server : null,
          username: type === "xtream" ? b.username : null,
          password: type === "xtream" ? b.password : null,
          panel_id: panel?.id || null,
          code_id: null,
          expires_at: expires ?? existing?.expires_at ?? null,
          note: null,
        });
        return json(env, { status: "ok", mac });
      }

      if (path === "/api/remove" && m === "POST") {
        const b = (await req.json().catch(() => ({}))) as Row;
        const mac = normalizeMac(b.mac);
        if (!mac) return json(env, { status: "error", message: "Geçersiz MAC adresi" }, 400);
        await env.DB.prepare("DELETE FROM activations WHERE mac = ?").bind(mac).run();
        return json(env, { status: "ok" });
      }

      /* ---------- yönetici ---------- */
      if (path.startsWith("/api/admin/")) {
        if (!(await isAdmin(req, env))) return json(env, { status: "error", message: "Yetkisiz" }, 401);

        if (path === "/api/admin/check") return json(env, { ok: true });

        if (path === "/api/admin/panels") {
          if (m === "GET") {
            const rows = await all<Row>(env.DB.prepare("SELECT * FROM panels ORDER BY sort_order, id"));
            const cnt = await all<Row>(env.DB.prepare("SELECT panel_id, COUNT(*) AS n FROM activations WHERE panel_id IS NOT NULL GROUP BY panel_id"));
            const map = new Map(cnt.map(c => [c.panel_id, c.n]));
            return json(env, rows.map(p => ({ ...p, usedCount: map.get(p.id) || 0 })));
          }
          if (m === "POST") {
            const b = (await req.json()) as Row;
            if (!b.name || !/^https?:\/\//i.test(String(b.server || "")))
              return json(env, { status: "error", message: "Ad ve http(s):// sunucu adresi gerekli" }, 400);
            const pc = b.panelCode ? String(b.panelCode).trim() : null;
            if (pc && (await first(env.DB.prepare("SELECT id FROM panels WHERE panel_code = ?").bind(pc))))
              return json(env, { status: "error", message: "Bu panel kodu başka panelde kullanılıyor" }, 400);
            const r = await env.DB.prepare("INSERT INTO panels (name, server, panel_code) VALUES (?,?,?)").bind(b.name, String(b.server).replace(/\/+$/, ""), pc).run();
            return json(env, { ok: true, id: r.meta.last_row_id });
          }
        }
        match = path.match(/^\/api\/admin\/panels\/(\d+)$/);
        if (match) {
          const id = Number(match[1]);
          if (m === "PATCH") {
            const b = (await req.json()) as Row;
            const pc = b.panelCode === undefined ? null : String(b.panelCode).trim() || null;
            if (pc && (await first(env.DB.prepare("SELECT id FROM panels WHERE panel_code = ? AND id <> ?").bind(pc, id))))
              return json(env, { status: "error", message: "Bu panel kodu başka panelde kullanılıyor" }, 400);
            // Sunucu adresi değişirse, kullanan cihazlar uygulama açılışında yeni adresi otomatik alır.
            await env.DB
              .prepare("UPDATE panels SET name=COALESCE(?,name), server=COALESCE(?,server), active=COALESCE(?,active), panel_code=COALESCE(?,panel_code), updated_at=? WHERE id=?")
              .bind(b.name ?? null, b.server ? String(b.server).replace(/\/+$/, "") : null, b.active === undefined ? null : b.active ? 1 : 0, pc, now(), id)
              .run();
            if (b.server) await env.DB.prepare("UPDATE activations SET server=?, updated_at=? WHERE panel_id=? AND code_id IS NULL").bind(String(b.server).replace(/\/+$/, ""), now(), id).run();
            return json(env, { ok: true });
          }
          if (m === "DELETE") {
            await env.DB.prepare("DELETE FROM panels WHERE id = ?").bind(id).run();
            return json(env, { ok: true });
          }
        }

        if (path === "/api/admin/codes") {
          if (m === "GET") {
            const codes = await all(env.DB.prepare("SELECT * FROM codes ORDER BY updated_at DESC"));
            const counts = await all<Row>(env.DB.prepare("SELECT code_id, COUNT(*) AS n FROM activations WHERE code_id IS NOT NULL GROUP BY code_id"));
            const map = new Map(counts.map(c => [c.code_id, c.n]));
            return json(
              env,
              codes.map(c => ({ ...c, password: c.password ? "••••" : null, usedCount: map.get(c.id) || 0 }))
            );
          }
          if (m === "POST") {
            const b = (await req.json()) as Row;
            const type = b.type === "m3u" ? "m3u" : b.type === "xtream" ? "xtream" : null;
            if (!type) return json(env, { status: "error", message: "Tip seçin" }, 400);
            if (type === "m3u" && !/^https?:\/\//i.test(String(b.url || "")))
              return json(env, { status: "error", message: "M3U linki http(s):// ile başlamalı" }, 400);
            const panel = type === "xtream" ? await getPanel(env, Number(b.panelId) || null) : null;
            if (type === "xtream" && !panel) return json(env, { status: "error", message: "Panel seçin" }, 400);
            const code = b.code && String(b.code).trim() ? String(b.code).trim() : await generateCode(env);
            if (await first(env.DB.prepare("SELECT id FROM codes WHERE code = ?").bind(code)))
              return json(env, { status: "error", message: "Bu kod zaten var" }, 400);
            await env.DB
              .prepare("INSERT INTO codes (code, label, type, url, server, panel_id, username, password) VALUES (?,?,?,?,?,?,?,?)")
              .bind(code, b.label || null, type, type === "m3u" ? b.url : null, panel?.server || null, panel?.id || null, b.username || null, b.password || null)
              .run();
            return json(env, { ok: true, code });
          }
        }
        match = path.match(/^\/api\/admin\/codes\/(\d+)$/);
        if (match) {
          const id = Number(match[1]);
          if (m === "PATCH") {
            const b = (await req.json()) as Row;
            await env.DB
              .prepare(
                `UPDATE codes SET label=COALESCE(?,label), url=COALESCE(?,url), username=COALESCE(?,username),
                 password=CASE WHEN ? IS NULL OR ?='••••' THEN password ELSE ? END, panel_id=COALESCE(?,panel_id),
                 active=COALESCE(?,active), updated_at=? WHERE id=?`
              )
              .bind(b.label ?? null, b.url ?? null, b.username ?? null, b.password ?? null, b.password ?? null, b.password ?? null, b.panelId ?? null, b.active === undefined ? null : b.active ? 1 : 0, now(), id)
              .run();
            return json(env, { ok: true });
          }
          if (m === "DELETE") {
            await env.DB.prepare("DELETE FROM codes WHERE id = ?").bind(id).run();
            return json(env, { ok: true });
          }
        }

        if (path === "/api/admin/activations" && m === "GET") {
          const rows = await all<Row>(env.DB.prepare("SELECT * FROM activations ORDER BY updated_at DESC"));
          return json(env, rows.map(r => ({ ...r, effectiveStatus: effectiveStatus(r) })));
        }
        match = path.match(/^\/api\/admin\/activations\/(\d+)$/);
        if (match) {
          const id = Number(match[1]);
          if (m === "PATCH") {
            const b = (await req.json()) as Row;
            await env.DB
              .prepare("UPDATE activations SET status=COALESCE(?,status), expires_at=COALESCE(?,expires_at), customer_name=COALESCE(?,customer_name), updated_at=? WHERE id=?")
              .bind(b.status === "active" || b.status === "suspended" ? b.status : null, typeof b.expires === "string" ? b.expires || null : null, b.customerName ?? null, now(), id)
              .run();
            return json(env, { ok: true });
          }
          if (m === "DELETE") {
            await env.DB.prepare("DELETE FROM activations WHERE id = ?").bind(id).run();
            return json(env, { ok: true });
          }
        }
      }

      return json(env, { status: "error", message: "Bulunamadı" }, 404);
    } catch (e) {
      console.error("[croxtv]", e);
      return json(env, { status: "error", message: "Sunucu hatası: " + (e as Error).message }, 500);
    }
  },
};
