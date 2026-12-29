# CROX TV — Android build

## Output

The signed release APK is `CROXTV.apk` in this directory. Package ID: `com.crox.tv`. Version name: `2.0` (version code `1`). Minimum Android version: 6.0 (API 24); target API 34.

## Requirements

- JDK 21
- Android SDK platform 35 and build-tools 35.0.0
- Gradle 8.11.1 (no wrapper required)
- ARM64 host uses the SDK's native AAPT2 through `android.aapt2FromMavenOverride` in `gradle.properties`.

## Build and verify

```bash
cd /home/ubuntu/engplayer
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64
export ANDROID_HOME=/home/ubuntu/android-sdk
/home/ubuntu/gradle-8.11.1/bin/gradle assembleRelease --console=plain
cp app/build/outputs/apk/release/app-release.apk CROXTV.apk

/home/ubuntu/android-sdk/build-tools/35.0.0/apksigner verify --verbose --print-certs CROXTV.apk
/home/ubuntu/android-sdk/build-tools/35.0.0/aapt2 dump badging CROXTV.apk
```

The signing key is `engplayer.keystore` (PKCS12), alias `engplayer`, store and key password `engplayer2026`. Keep this keystore and its password secure: losing them prevents signed updates to an installed package. `KEYSTORE`, `KS_PASS`, and `KEY_ALIAS` environment variables override the signing configuration. The existing key is retained for continuity; its certificate subject is a legacy identifier and is not an application UI label.

## Branding and API configuration

The backend is a Cloudflare Worker, not a Manus-hosted service. Put the deployed Worker origin, including `https://`, as a single line in `/home/ubuntu/engplayer/api_base.txt` before building. The build reads and trims this override, then generates both `BuildConfig.API_BASE` and `BuildConfig.BRANDING_URL` (`API_BASE + "/api/branding"`). If the file is absent or blank, the fallback origin is `https://croxtv-api.example.workers.dev`; replace that placeholder with the real deployed Worker origin for production.

The API contract is `GET /api/device/{mac}`, `GET /api/code/{code}`, `POST /api/code/activate` (JSON `{"code","mac","name","username?","password?"}`), and `GET /api/branding`. Code responses also carry `server`, `username`, `password`, and `url` when applicable. Relative branding asset URLs are resolved against the configured Worker origin, so the Worker must serve its images at those returned paths or return absolute image URLs.

On startup, the app GETs `/api/branding`, caches valid branding in SharedPreferences, and falls back to the last valid cache if offline. Supported fields are `app_name`, `logo_url`, `background_url`, `server`, `m3u_url`, and `panels`. `panels` can be an array or object and is preserved in the cache. Relative image paths beginning with `/` are resolved against the configured API origin. Legacy default branding names are normalized to **CROX TV**.

The activation screen uses the remote background, remote logo, and branding name. If remote images are unavailable, it uses the bundled logo and dark branded gradient. To replace bundled artwork:

- `app/src/main/res/drawable-nodpi/logo.png` — in-app fallback logo.
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher.png` — launcher icon.
- `app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png` — adaptive-icon foreground.
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` and `app/src/main/res/values/colors.xml` — adaptive-icon definition and background.

No branding is required to replace the launcher artwork. Supply a new release build after changing resources. Keep the remote app name `CROX TV` unless a different final product name is approved.

## Activation and playback

Devices poll `GET {API_BASE}/api/device/{MAC}` every four seconds. Pending devices wait for activation; active accounts save their name, expiry, M3U or Xtream credentials, and panel locally and open the dashboard. Suspended and expired responses show their server messages and block catalog access. Account logout removes the saved activation and playlists.

The activation QR code uses ZXing and encodes `{API_BASE}/?mac=<MAC>` with the configured Worker origin. The screen provides the required `Kod` field (placeholder `Örn. 1122`), `Kontrol et`, and `İnbox` controls. Checking a code calls `GET /api/code/{code}`, shows the returned label, selects M3U or Xtream according to its type, and prefills the credential fields below the code with the returned URL, panel, server, username, and password. An optional name (default `Misafir` for a code activation, `Abone` for direct login) is submitted with `POST /api/code/activate`. A successful response displays `Yüklendi, liste geliyor...`; the existing four-second device polling waits for the server-side activation.

Without a code, users can immediately enter an M3U Link or select/enter an Xtream panel and credentials, then press `Giriş Yap`. This is an offline local login: an active activation is saved in SharedPreferences and the dashboard opens immediately, without a credential-verification request. Codes requiring credentials can use the same prefilled fields.

İnbox remains available as a dialog for the paid-customer/manual entry path. Its M3U Link and Xtream Codes tabs read `branding.panels` and offer panel-name chips with their server addresses. A manual panel server field is available if branding is unavailable. Both dialog forms also save an active activation locally and open the dashboard immediately, without a login-verification request. A hidden manual test login remains available by tapping the activation logo five times quickly.

Supported content includes M3U live/movie/series entries and Xtream Codes catalogs, series episodes, and short EPG. Playback uses Android Media3/ExoPlayer, HLS, HTTP/HTTPS, remote-control-friendly focus navigation, automatic retry, and PIN-protected settings. Default settings PIN: `8876`.

## Unit checks

```bash
ANDROID_HOME=/home/ubuntu/android-sdk /home/ubuntu/gradle-8.11.1/bin/gradle testReleaseUnitTest --console=plain
```

Tests cover branding normalization, relative asset URLs, activation response parsing, M3U classification, and the exact QR payload.

Additional regression coverage checks branding panel chips and free-code label/panel response parsing.
