# TuiVoz Android

Native Kotlin + Jetpack Compose Android client for the TuiVoz JSON API (`/api/v1/*`).
Package: `app.tuivoz`.

The app talks only to the TuiVoz Vercel host (default `https://tuivoz.vercel.app`), never directly to `voz.vn`.
All TuiVoz web client-side behavior is ported to Kotlin modules: settings, theme palettes, filters, smilies/emoji picker, sticker albums/recent, BBCode editor, forum proxy helpers.

## Features

- **Auth**: first-run TuiVoz host setup (domain or full link normalized to origin), OAuth2 + PKCE via TuiVoz-hosted `/api/v1/auth/mobile-login` in an in-app WebView, redirect `vozma26://oauth`, encrypted session token storage (Android Keystore AES/GCM), multi-account switch/logout with isolated per-account WebView cookies/localStorage, automatic re-OAuth prompt when session expires, account WebView data removed on manual logout.
- **Forum**: node tree, forum/search-forum threads, new threads feed, pagination, create thread, sticky/locked/unread markers.
- **Thread**: post rendering (HTML + BBCode fallback + smilies/images), reactions with catalog/counts/reactor list, bookmark, report, warn, edit/delete post, quote/reply, watch, mark read, move/update/delete thread, attachments upload/delete/download.
- **Editor**: visual BBCode editor with inline image/sticker preview + web-style resize overlay, source mode toggle, gallery image picker + pik.vn upload, smilies catalog + unicode emoji, sticker picker (recent + albums), attachment key/upload flow.
- **Search**: post/thread search, member search, results with pagination.
- **Alerts & DM**: alerts list/mark read, conversations list/detail/reply/edit/leave/create, polling worker for unread notifications.
- **Users**: profile header, wall posts, wall comments, create post/comment, DM from profile.
- **Lists**: bookmarks, watched threads.
- **Settings** (mirrors TuiVoz web defaults):
  - Appearance: theme (`auto`, `light`, `dark`, `catppuccin-mocha`), font choice, post/UI font scale 80–200%.
  - System: infinite scroll, data saving, banned user mode, full numbers, image/proxy/optimize toggles, push polling, reactor names, auto-hide/merge chrome, anonymous mode/mimic.
  - Shortcuts, filters (hide/delete/highlight, conditions, regex/wildcard, custom URL rules), stickers (Imgur album import, pik.vn upload albums, recent), forum tools (WebView login cookie capture, keep-alive, session, beacon, SAM telemetry), backup/restore JSON, account/server.
- **Theme/design**: TuiVoz palette tokens (dark chrome header/nav, orange accent, blue-gray block headers, light/dark/Catppuccin Mocha content areas), block/row/post layouts matching the web client. Mobile chrome matches TuiVoz web: edge-to-edge insets, web SVG logo, merged shortcuts header, breadcrumbs, full-bleed blocks, outline icons, stacked mobile post cards.

## Module map

```
app/src/main/java/app/tuivoz/
  MainActivity.kt, TuiVozApp.kt       Compose host, deep link, Application graph, WorkManager
  core/                               AppGraph, Cookies, Formatters (Fmt), JSON helpers, models, Prefs, SecureSessionStore, Url normalization, WebProfileStore
  data/                               TuiVozApi (all /api/v1 endpoints), AppState, AuthRepository, CatalogRepository, Lookup
  settings/                           AppSettings defaults/normalization, SettingsStore, Theme palettes
  filters/                            Filter models/matching engine (web filters/match.js port), FilterStore
  bbcode/                             BBCode quote/plain/fallback HTML helpers
  stickers/                           Sticker models/store, ImageCodec (decode/compress), Imgur import, pik.vn uploader
  ui/components/                      Common, Form controls, BbCodeView, Editor, EditorVisual, EditorPickers, MemberCardPopup, ThreadRow, PostCard, PostScreenshot
  webview/                            BaseWebViewScreen, OAuthWebViewScreen, WebProfiles (per-account/guest isolation)
  feature/                            Screens + navigation: BaseUrlSetup, Home, Forum, Thread (+ dialogs), Compose, Search, Alerts, DM, Lists, User, Settings shell/tabs, ForumLogin, StickerManagerPanel
  work/                               UnreadPollWorker (alerts/DM polling)
```

See [docs.md](./docs.md) for full architecture, data flow, file tree, and build details — including §8 *Coding conventions*: **reuse shared modules instead of re-implementing helpers; keep code short.**

## GitHub Actions

### 1. Debug APK (`android-debug.yml`)

Runs on push to `main` and `workflow_dispatch`.
Decodes the release keystore secrets, builds `assembleDebug` signed with the same release key, uploads `tuivoz-debug-apk` artifact, then sends the APK to Telegram via `TELEGRAM_BOT_TOKEN` / `TELEGRAM_CHAT_ID`.

### 2. Release APK (`android-release.yml`)

Manual `workflow_dispatch` with inputs:

- `version_name` — release version name (e.g. `1.2.0`)
- `version_code` — integer version code

Required repository secrets (used by both workflows):

- `ANDROID_KEYSTORE_BASE64` — base64 of the release keystore (`.jks`)
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Workflow decodes the keystore, builds `assembleRelease` with `-PversionName` / `-PversionCode` and signing properties, then publishes a GitHub Release tagged `v<version_name>` with `tuivoz-<version_name>.apk` attached.

### Local build

Open the project in Android Studio or run with Gradle 8.9 + JDK 17:

```bash
gradle assembleDebug
# release with properties:
gradle assembleRelease \
  -PversionName=1.0.0 -PversionCode=1 \
  -PreleaseStoreFile=/path/release.jks \
  -PreleaseStorePassword=... -PreleaseKeyAlias=... -PreleaseKeyPassword=...
```

## Notes

- API base URL is set on first launch (`BaseUrlSetupScreen`) and can be edited later in Settings → Hệ thống; full links are stripped to the origin.
- Forum-only proxy endpoints need `xf_*` cookies. Open Settings → Forum → Đăng nhập forum; the WebView stores cookies for the TuiVoz host and forwards them to `/api/v1/forum/*`, `/api/v1/push/*`, `/api/v1/support/*`.
- Native notifications use periodic alerts/DM polling. Web Push requires a standard Web Push subscription; Android FCM tokens are not Web Push.
- Be Vietnam/Cantarell/Segoe/SF/Roboto fonts bundled from TuiVoz web assets under `res/font/` and selectable in Settings.