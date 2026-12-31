# FleetHub

**FleetHub** is an Android app (Kotlin + Jetpack Compose + Material 3) for monitoring multiple logistics transporters across **GeoTrackers**, **Fleetx**, and **custom GPS tracking portals** from a single dashboard — with isolated persistent sessions and encrypted local credential storage.

## Download

Grab the latest installable APK from the [Releases](https://github.com/chaturgamer269-ai/Fleet-hub-/releases) page (current: **v1.0.6**).

## Features

- **Custom Transporter Names** — Label each fleet clearly (e.g., *Coldchain Logistics*, *Transking*) independently of its login ID.
- **Multi-Site Support** — Built-in presets for:
  - **GeoTrackers** (`https://www.geotrackers.com/GTWeb/servlets/ShowVehicles`)
  - **GeoTrackers (.in)** (`https://www.geotrackers.in/GTWeb/servlets/ShowVehicles`)
  - **Fleetx** (`https://app.fleetx.io/`)
  - **Custom Site** — Add any other web tracking portal URL.
- **Isolated Multi-Account Sessions** — Uses Android WebView `ProfileStore` (`androidx.webkit:1.12.1`) so every transporter gets its own separate cookie jar and web storage (with encrypted fallback cookie switching on older WebViews).
- **1-Tap Quick Switcher & LRU Tab Pool** — Switch between active transporters from the top chip bar without re-logging in (supports up to `10` live tabs kept ready in memory).
- **Background & Foreground Auto-Refresh (default: 40 min)** — Uses an Application-scoped `WebViewPool` and optional `KeepAliveService` foreground service (quiet persistent notification with **Refresh Now** and **Stop** actions + Doze-safe `AlarmManager` wake checks) so active tabs keep refreshing even after you exit FleetHub. Configurable `15m / 30m / 40m / 60m` globally and per account; always skips login, Cloudflare verification, loading, and popup report screens.
- **Low-Cache Mode & Auto-Clear on Exit** — Keeps temporary HTTP/map/GPU cache minimal (`LOAD_NO_CACHE`) and safely clears cache whenever you leave FleetHub (plus a manual **Clear Cache Now** button with live size readout in **Settings**). Strictly preserves cookies, `localStorage`, `sessionStorage`, IndexedDB, and saved logins.
- **Safe, Domain-Locked Autofill** — Fills saved User ID & Password only on the matching portal domain. Never auto-submits and never bypasses Cloudflare Turnstile or CAPTCHA checks.
- **Trip History & Report Support** —
  - Real same-profile popup report windows (`onCreateWindow`) for `POST` / `window.open()` reports and legacy date pickers.
  - Activity-backed `WebView` via `MutableContextWrapper` for native Android `<input type="date">`, dropdowns, and JS `alert()`/`confirm()`/`prompt()` dialogs.
  - Native **`blob:` / `data:`** report exports (Excel `.xlsx`/`.xls`, CSV, PDF, ZIP) saved directly to **Downloads** via `MediaStore`, with a 1-tap **Open** banner.
  - Standard `http`/`https` downloads via `DownloadManager` with each account's own cookies.
  - Main-frame error and renderer out-of-memory recovery banner with **Retry**.
- **Local Security** —
  - Credentials encrypted at rest with hardware-backed **Android Keystore AES-256-GCM** inside `noBackupFilesDir`.
  - Cloud backup and device transfer disabled (`android:allowBackup="false"`).
  - Screenshot & Recents blocking (`FLAG_SECURE`) and optional **Biometric / Device PIN** app lock.

## Notes on Platform Sessions

- **Fleetx** uses long-lived tokens and stays logged in across app restarts.
- **GeoTrackers** uses Tomcat session-only cookies (`JSESSIONID`, `ROUTEID` with no expiry) and Cloudflare Turnstile on login. Keeping **Settings → Keep refreshing in background** ON (plus setting FleetHub's Android battery mode to **Unrestricted**) helps active tabs stay logged in after you exit the app — though server restarts, phone reboots, or force-closing the app will still require logging in again.

## Build From Source

Requirements: JDK 17+, Android SDK (`compileSdk 35`, `minSdk 26`), Gradle 8.8+ (or Android Studio).

```bash
gradle testDebugUnitTest assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Project Structure

- `app/src/main/java/com/fleethub/tracker/data/` — Models, platform presets, `AutoRefreshPolicy`, Keystore AES-256-GCM crypto, encrypted repository
- `app/src/main/java/com/fleethub/tracker/service/` — `KeepAliveService` foreground service with Doze-safe wake alarm and notification controls
- `app/src/main/java/com/fleethub/tracker/web/` — Multi-profile `SessionManager`, LRU `WebViewPool`, `CacheManager`, safe `AutofillScripts`, `ReportDownloadHelper`
- `app/src/main/java/com/fleethub/tracker/security/` — Optional `BiometricHelper`
- `app/src/main/java/com/fleethub/tracker/ui/` — Material 3 theme, ViewModel, Dashboard, Add/Edit, Tracker Workspace, and Settings screens
- `app/src/test/` — JVM unit tests for autofill host security, URL validation, masking, report downloads, auto-refresh policy, and safe cache cleanup

## Changelog

- **v1.0.6** — Added login-safe `CacheManager`, **Clear cache when leaving app** (default ON), **Low cache mode** (`LOAD_NO_CACHE`, default ON), and **Storage & Cache** section in **Settings** with live size readout and **Clear Cache Now**.
- **v1.0.5** — Added background Keep-Alive foreground service (`KeepAliveService`) with Doze-safe `AlarmManager` wake checks, Application-scoped `WebViewPool` (so live tabs survive exiting `MainActivity`), **Refresh Now / Stop** notification controls, and Battery Settings shortcut.
- **v1.0.4** — Added foreground-only tab auto-refresh (default 40 min, configurable `15m / 30m / 40m / 60m` + per-account toggle) and expanded live kept-alive tabs up to `10`.
- **v1.0.3** — Added native `blob:` / `data:` report downloading for Fleetx Excel/CSV/PDF exports with 1-tap **Open** banner.
- **v1.0.2** — Fixed blank white Trip History/report pages with same-profile popup windows, Activity-backed date pickers/dialogs, `DownloadManager` support, and error/OOM recovery.
- **v1.0.1** — Fixed Cloudflare verification compatibility by keeping Android System WebView's unmodified `User-Agent` and Client Hints; added Wide Map Layout scaling and Browser fallback button.
- **v1.0.0** — Initial multi-transporter dashboard with isolated profiles, encrypted credential storage, and safe autofill.
