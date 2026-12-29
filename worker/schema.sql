-- CROX TV · Cloudflare D1 şeması
-- wrangler d1 execute croxtv --remote --file=./schema.sql

CREATE TABLE IF NOT EXISTS panels (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  server TEXT NOT NULL,
  active INTEGER NOT NULL DEFAULT 1,
  sort_order INTEGER NOT NULL DEFAULT 0,
  panel_code TEXT,
  created_at TEXT NOT NULL DEFAULT (datetime('now')),
  updated_at TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS codes (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  code TEXT NOT NULL UNIQUE,
  label TEXT,
  type TEXT NOT NULL CHECK (type IN ('m3u', 'xtream')),
  url TEXT,
  server TEXT,
  panel_id INTEGER,
  username TEXT,
  password TEXT,
  active INTEGER NOT NULL DEFAULT 1,
  created_at TEXT NOT NULL DEFAULT (datetime('now')),
  updated_at TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS activations (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  mac TEXT NOT NULL UNIQUE,
  customer_name TEXT,
  type TEXT NOT NULL CHECK (type IN ('m3u', 'xtream')),
  url TEXT,
  server TEXT,
  username TEXT,
  password TEXT,
  panel_id INTEGER,
  code_id INTEGER,
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'suspended')),
  expires_at TEXT,          -- 'YYYY-MM-DD' (o günün sonuna kadar geçerli)
  note TEXT,
  last_seen_at TEXT,
  created_at TEXT NOT NULL DEFAULT (datetime('now')),
  updated_at TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE INDEX IF NOT EXISTS idx_activations_code ON activations(code_id);

-- 002: paneller için kısa panel kodu (müşteri sadece bu kodu + kullanıcı adı/şifre girer)
-- Mevcut kurulumlarda: wrangler d1 execute croxtv --remote --file=./migrations/002_panel_code.sql

-- 003: yönetici girişi (e-posta + şifre) ve oturumlar
CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS admin_sessions (token TEXT PRIMARY KEY, expires_at TEXT NOT NULL, created_at TEXT NOT NULL DEFAULT (datetime('now')));
