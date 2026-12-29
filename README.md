# CROX TV

IPTV cihaz aktivasyon sistemi. Üç parça vardır ve hepsi ücretsiz hizmetlerle çalışır:

| Parça | Nerede barınır | Ücret |
| --- | --- | --- |
| `web/` müşteri + yönetici sitesi | GitHub Pages | Ücretsiz |
| `worker/` API + veritabanı (D1) | Cloudflare Workers | Ücretsiz plan (günde 100.000 istek, 5 GB D1) |
| `android/` TV / telefon uygulaması | APK: GitHub Actions + GitHub Releases | Ücretsiz |

## Nasıl çalışır?

1. Müşteri televizyonda uygulamayı açar. Ekranda **MAC adresi**, siteye giden **QR kod** ve **Kod** alanı görünür.
2. Müşteri `SİTEADRESİ/?mac=...` (QR ile) sayfaya gelir.
   - **Kod** yazıp "Kontrol et" derse, koda bağlı kullanıcı adı + şifre (veya M3U linki) altına otomatik gelir.
   - Kodu yoksa Xtream (panel + kullanıcı adı + şifre) ya da M3U linkini kendisi yazar.
3. "Giriş Yap" denince kayıt API'ye düşer. Uygulama 4 saniyede bir `/api/device/MAC` sorgular ve **kendiliğinden açılır**.
4. Uygulamadaki **İnbox** butonu da aynı girişlerin uygulamadan yapılmasını sağlar.

---

## Kurulum (tek seferlik, yaklaşık 15 dakika)

### 1) GitHub'a yükle

1. github.com'da **New repository** ile `croxtv` adlı bir depo aç (Public önerilir).
2. Bu klasörü gönder:

```bash
git init
git add .
git commit -m "CROX TV"
git branch -M main
git remote add origin https://github.com/KULLANICI/croxtv.git
git push -u origin main
```

### 2) Siteyi yayınla (GitHub Pages)

Depo → **Settings → Pages → Source: GitHub Actions**. `Deploy site` işi bitince site şurada olur:

```
https://KULLANICI.github.io/croxtv/
```

### 3) API'yi ve veritabanını aç (Cloudflare)

1. cloudflare.com'da ücretsiz hesap aç.
2. **Workers & Pages → Create → Database (D1)** → ad: `croxtv` → oluştur, **Database ID**'yi kopyala.
   (Ya da bilgisayarında: `cd worker && npx wrangler d1 create croxtv`)
3. `worker/wrangler.toml` dosyasında `database_id` alanına kopyaladığın ID'yi yaz,
   `SITE_URL` alanına GitHub Pages adresini yaz (`https://KULLANICI.github.io/croxtv`).
4. Yönetici şifresini belirle:

```bash
cd worker
npm install
npx wrangler d1 execute croxtv --remote --file=./schema.sql   # tabloları oluşturur
npx wrangler secret put ADMIN_TOKEN                           # yönetici şifresi
npx wrangler deploy                                           # ilk yayın
```

Buradan sonraki yayınlar otomatik olur. İki yoldan biri:

- **GitHub Actions:** Cloudflare'da **My Profile → API Tokens → Create Token → "Edit Cloudflare Workers"** şablonunu kullan. Token ve Account ID'yi deponun **Settings → Secrets and variables → Actions** bölümüne `CLOUDFLARE_API_TOKEN` ve `CLOUDFLARE_ACCOUNT_ID` olarak ekle. `D1_DATABASE_ID` ve `SITE_URL`'i **Variables** kısmına ekle.
- **Cloudflare paneli:** Workers & Pages → Create → **Connect to Git** → depoyu seç. Root: `worker`, Build command: `npm install`, Deploy command: `npx wrangler deploy`.

API adresi: `https://croxtv-api.KULLANICI.workers.dev`

### 4) Siteyi API'ye bağla

`web/config.js` içine API adresini yaz:

```js
window.CROX_API = "https://croxtv-api.KULLANICI.workers.dev";
```

Kaydet, gönder. GitHub Actions siteyi yeniden yayınlar.

### 5) Yönetim paneli

`https://KULLANICI.github.io/croxtv/admin.html` → adım 3.4'te koyduğun `ADMIN_TOKEN` şifresiyle gir.

- **Paneller:** Xtream sunucuları (ad + adres). 3–4 panel ekleyebilirsin.
- **Kodlar:** Bir koda panel + kullanıcı adı + şifre ya da M3U linki bağla. Kod boş bırakılırsa 4 haneli otomatik üretilir (ör. 1122).
- **Cihazlar:** MAC, müşteri, kullanım süresi, askıya alma / aktifleştirme, bitiş tarihi, silme.

### 6) Uygulama (APK)

Keystore'u bir kez üret ve gizli değer olarak ekle:

```bash
keytool -genkeypair -v -keystore engplayer.keystore -alias engplayer -keyalg RSA -keysize 2048 -validity 10000 -storetype PKCS12
base64 -w0 engplayer.keystore     # çıktıyı kopyala (Windows: certutil -encode engplayer.keystore k.txt)
```

Depo → **Settings → Secrets and variables → Actions**:

| Tür | Ad | Değer |
| --- | --- | --- |
| Secret | `KEYSTORE_B64` | base64 keystore |
| Secret | `KS_PASS` | keystore şifresi |
| Secret | `KEY_ALIAS` | `engplayer` |
| Variable | `API_BASE` | `https://croxtv-api.KULLANICI.workers.dev` |

Sonra **Actions → Build APK → Run workflow** ya da `git tag v1.0 && git push --tags` ile APK üretilir (`CROXTV.apk`, ayrıca Releases sayfasında).

---

## Geliştirici notları

- Veritabanı şeması: `worker/schema.sql`. Şema değişirse aynı `d1 execute` komutu yeniden çalıştırılır.
- API uçları `worker/src/index.ts` başında listelidir.
- Android uygulaması API adresini `android/api_base.txt` (Actions'ta `API_BASE` değişkeninden yazılır) ya da `android/app/build.gradle.kts` içindeki varsayılandan alır.
- Logo / arka plan: `web/img/logo.png`, `web/img/icon.png`, `web/img/bg.jpg`. Kendi logonu bu adlarla değiştirmen yeterli.
