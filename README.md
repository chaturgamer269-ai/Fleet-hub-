# FleetHub

**FleetHub** is an Android app (Kotlin + Jetpack Compose + Material 3) for monitoring multiple logistics transporters across **GeoTrackers**, **Fleetx**, and **custom GPS tracking portals** from a single dashboard — with isolated persistent sessions and encrypted local credential storage.

## Download

Grab the latest installable APK from the [Releases](https://github.com/chaturgamer269-ai/Fleet-hub-/releases) page (current: **v1.0.8**).

## Features

- **Custom Transporter Names** — Label each fleet clearly (e.g., *Coldchain Logistics*, *Transking*) independently of its login ID.
- **Multi-Site Support** — Built-in presets for:
  - **GeoTrackers** (`https://www.geotrackers.com/GTWeb/servlets/ShowVehicles`)
  - **GeoTrackers (.in)** (`https://www.geotrackers.in/GTWeb/servlets/ShowVehicles`)
  - **Fleetx** (`https://app.fleetx.io/`)
  - **Custom Site** — Add any other web tracking portal URL.
- **Isolated Multi-Account Sessions** — Uses Android WebView `ProfileStore` (`androidx.webkit:1.12.1`) so every transporter gets its own separate cookie jar and web storage (with encrypted fallback cookie switching on older WebViews).
- **1-Tap Quick Switcher & LRU Tab Pool** — Switch between active transporters from the top chip bar without re-logging in (supports up to `10` live tabs kept ready in memory).
- **Battery-Optimized Background & Foreground Auto-Refresh (default: 40 min)** — Pauses inactive WebViews and Chromium JS timers (`onPause()` / `pauseTimers()`) whenever FleetHub is in the background or a tab isn't visible. `KeepAliveService` schedules a single exact wake alarm only when the earliest eligible tab needs refreshing, wakes it briefly to reload, then pauses it again. Configurable `15m / 30m / 40m / 60m` globally and per account; always skips login, Cloudflare verification, loading, and popup report screens.
- **Smart Cache Management (≤ 25 MB)** — Reuses small JS/CSS assets during 40m refreshes to avoid LTE radio battery drain, trims temporary cache automatically once it exceeds `25 MB` (or choose **Always clear** / **Off** / **Strict no-cache mode**), and includes a **Clear Cache Now** button with live size readout. Strictly preserves cookies, `localStorage`, `sessionStorage`, IndexedDB, and saved logins.
- **Safe, Domain-Locked Autofill** — Fills saved User ID & Password only on the matching portal domain. Never auto-submits and never bypasses Cloudflare Turnstile or CAPTCHA checks.
- **Trip History & Report Support** —
  - Real same-profile popup report windows (`onCreateWindow`) for `POST` / `window.open()` reports and legacy date pickers.
  - Touch panning, pinch-to-zoom, and double-tap zoom inside legacy **OpenLayers 2** maps (GeoTrackers Trip History), while keeping normal page scroll/zoom everywhere outside the map.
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

- `app/src/main/java/com/fleethub/tracker/data/` — Models, platform presets, `AutoRefreshPolicy`, `CacheCleanupPolicy`, Keystore AES-256-GCM crypto, encrypted repository
- `app/src/main/java/com/fleethub/tracker/service/` — `KeepAliveService` foreground service with exact wake alarms and notification controls
- `app/src/main/java/com/fleethub/tracker/web/` — Multi-profile `SessionManager`, LRU `WebViewPool` with active pause/resume, `CacheManager`, `MapTouchHelper`, safe `AutofillScripts`, `ReportDownloadHelper`
- `app/src/main/java/com/fleethub/tracker/security/` — Optional `BiometricHelper`
- `app/src/main/java/com/fleethub/tracker/ui/` — Material 3 theme, ViewModel, Dashboard, Add/Edit, Tracker Workspace, and Settings screens
- `app/src/test/` — JVM unit tests for autofill host security, URL validation, masking, report downloads, auto-refresh policy, safe cache cleanup, and map touch helper

## Changelog

- **v1.0.8** — Added touch panning, 2-finger pinch-to-zoom, and double-tap zoom inside legacy OpenLayers 2 maps (GeoTrackers Trip History) via `MapTouchHelper`, while preserving normal scrolling/zooming outside the map.
- **v1.0.7** — Major battery optimization: paused inactive/background WebViews & Chromium JS timers (`onPause()`/`pauseTimers()`), removed 30s background polling, switched `KeepAliveService` to exact next-due `AlarmManager` wakeups (and skips WakeLocks when idle), replaced default `LOAD_NO_CACHE` LTE drain with **Smart (≤25 MB)** cache policy.
- **v1.0.6** — Added login-safe `CacheManager`, **Clear cache when leaving app** (default ON), **Low cache mode** (`LOAD_NO_CACHE`, default ON), and **Storage & Cache** section in **Settings** with live size readout and **Clear Cache Now**.
- **v1.0.5** — Added background Keep-Alive foreground service (`KeepAliveService`) with Doze-safe `AlarmManager` wake checks, Application-scoped `WebViewPool` (so live tabs survive exiting `MainActivity`), **Refresh Now / Stop** notification controls, and Battery Settings shortcut.
- **v1.0.4** — Added foreground-only tab auto-refresh (default 40 min, configurable `15m / 30m / 40m / 60m` + per-account toggle) and expanded live kept-alive tabs up to `10`.
