# TuiVoz Android

Native Kotlin + Jetpack Compose Android client for the TuiVoz JSON API (`/api/v1/*`).
Package: `app.tuivoz`.

The app talks only to the TuiVoz Vercel host (default `https://tuivoz.vercel.app`), never directly to `voz.vn`.
All TuiVoz web client-side behavior is ported to Kotlin modules: settings, theme palettes, filters, Voz smilies picker/cache, sticker albums/recent, BBCode editor, forum proxy helpers.

## Features

- **Auth**: first-run TuiVoz host setup (domain or full link normalized to origin), OAuth2 + PKCE via TuiVoz-hosted `/api/v1/auth/mobile-login` in an in-app WebView, redirect `vozma26://oauth`, encrypted session token storage (Android Keystore AES/GCM), multi-account switch/logout with isolated per-account WebView cookies/localStorage, automatic re-OAuth prompt when session expires, account WebView data removed on manual logout.
- **Forum**: node tree, forum/search-forum threads, new threads feed, pagination, create thread, sticky/locked/unread markers.
- **Thread**: post rendering (HTML + BBCode fallback + smilies/images), TuiVoz web-compatible media embeds (YouTube, Vimeo, Dailymotion, Facebook, Spotify, SoundCloud, TikTok, Douyin, X/Twitter, Reddit, Imgur, Flickr oEmbed) in isolated no-storage WebViews that size to the post and destroy on page/thread/app leave; web-style image gallery/lightbox for post and attachment images (swipe, zoom, download), non-image attachments saved through Android's file picker (`ACTION_CREATE_DOCUMENT`, like JSON backup export), reactions with catalog/counts/reactor list, bookmark, report, warn, edit/delete post, quote/reply, watch, mark read, move/update/delete thread, attachments upload/delete/download.
- **Editor**: visual BBCode editor with inline `[IMG]`/sticker/`[ATTACH]` images + web-style resize overlay, Voz smilie rendering/cache, full BBCode preview toggle (quotes, users, smilies, attachments), source mode toggle, gallery image picker + pik.vn upload, Voz-only smilie picker (2x sharp, cached), sticker picker (recent + albums), attachment key/upload flow.
- **Search**: post/thread search, member search, results with pagination.
- **Alerts & DM**: alerts list/mark read, conversations list/detail/reply/edit/leave/create.
- **Users**: profile header, wall posts, wall comments, create post/comment, DM from profile.
- **Lists**: bookmarks, watched threads.
- **Settings** (mirrors TuiVoz web defaults):
  - Appearance: theme (`auto`, `light`, `dark`, `catppuccin-mocha`), font choice, post/UI font scale 80–200%.
  - System: infinite scroll, data saving, embed playback (default *Bấm để tải embed*; option *Luôn chạy embed*), cache manager (default *Bật lưu bộ nhớ tạm*; post images, user avatars and Voz smilies cached on disk in the app cache directory, which Android can clear, with retention days default 7 and max MB default 1000; *Tắt lưu bộ nhớ tạm* keeps images in memory only and clears disk cache; API JSON is never written to disk), RAM manager (*Quản lí bộ nhớ ram*, *Số lượng trang lưu trong bộ nhớ ram* default 5; recent viewed thread pages stay in an LRU in RAM for instant back navigation, pages beyond the limit reload from network and images can come from disk cache if enabled), banned user mode, full numbers, image/proxy/optimize toggles, reactor names, auto-hide/merge chrome, anonymous mode/mimic.
  - Shortcuts, filters (hide/delete/highlight, conditions, regex/wildcard, custom URL rules), stickers (Imgur album import, pik.vn upload albums, recent), forum tools (WebView login cookie capture, keep-alive, session, beacon, SAM telemetry), backup/restore JSON, account/server.
- **Theme/design**: TuiVoz palette tokens (dark chrome header/nav, orange accent, blue-gray block headers, light/dark/Catppuccin Mocha content areas), block/row/post layouts matching the web client. Mobile chrome matches TuiVoz web: edge-to-edge insets, transparent hidden navigation bar (`BEHAVIOR_DEFAULT` on Android 12+ so back gesture fires on first swipe), web SVG logo, merged shortcuts header, breadcrumbs, full-bleed blocks, outline icons, stacked mobile post cards.

## Module map

```
app/src/main/java/app/tuivoz/
  MainActivity.kt, TuiVozApp.kt       Compose host, deep link, Application graph
  core/                               AppGraph, Cookies, Formatters (Fmt), JSON helpers, models, Prefs, SecureSessionStore, Url normalization, WebProfileStore
  cache/                              ContentCache (post/avatar/smilie image disk cache in app cacheDir with TTL/size, system-clearable), ContentCacheImageFetcher (Coil fetcher + memory-only fallback), PageRamCache (bounded in-memory LRU of recent thread API pages). API JSON is never written to disk.
  data/                               TuiVozApi (all /api/v1 endpoints), AppState, AuthRepository, CatalogRepository, Lookup
  settings/                           AppSettings defaults/normalization, SettingsStore, Theme palettes
  filters/                            Filter models/matching engine (web filters/match.js port), FilterStore
  bbcode/                             BBCode quote/plain/fallback HTML helpers
  stickers/                           Sticker models/store, ImageCodec (decode/compress), Imgur import, pik.vn uploader
  ui/components/                      Common, Form controls, BbCodeView, GalleryOverlay, Editor, EditorVisual, EditorPickers, SmilieCache, MemberCardPopup, ThreadRow, PostCard, PostScreenshot
  files/                              DeviceFiles (JSON/text picker+saver), AttachmentFiles (any-file picker, attachment save-to-device)
  webview/                            BaseWebViewScreen, OAuthWebViewScreen, WebProfiles (per-account/guest isolation), IsolatedWebView + EmbedWebView (no-storage post media embeds; destroyed on page/thread/app leave)
  feature/                            Screens + navigation: BaseUrlSetup, Home, Forum, Thread (+ dialogs), Compose, Search, Alerts, DM, Lists, User, Settings shell/tabs, ForumLogin, StickerManagerPanel
```

See [docs.md](./docs.md) for full architecture, data flow, file tree, and build details — including §8 *Coding conventions*: **reuse shared modules instead of re-implementing helpers; keep code short.**

## GitHub Actions

### 1. Release APK on push (`android-debug.yml`)

Runs on push to `main` and `workflow_dispatch`.
Decodes the release keystore secrets, builds the release APK (`assembleRelease`), uploads `tuivoz-release-apk` artifact, then sends the APK to Telegram via `TELEGRAM_BOT_TOKEN` / `TELEGRAM_CHAT_ID`.

### 2. Generate Baseline and Startup Profiles (`baseline-profile.yml`)

Run this workflow manually after major startup, navigation, forum, thread, or search UI changes. It boots an API 35 emulator, runs the guest startup/browse journey, and commits changed generated profiles under `app/src/release/generated/baselineProfiles/` with `[skip ci]`. No release keystore secrets are required. The profiles are included in the regular release APK; the generator module is not shipped.

### 3. Release APK (`android-release.yml`)

Manual `workflow_dispatch` with inputs:

- `version_name` — release version name (e.g. `1.2.0`)
- `version_code` — integer version code

Required repository secrets (used by both workflows):

- `ANDROID_KEYSTORE_BASE64` — base64 of the release keystore (`.jks`)
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Workflow decodes the keystore, builds the universal `assembleRelease` APK with `-PversionName` / `-PversionCode` and signing properties, then publishes a GitHub Release tagged `v<version_name>` with `Tuivoz.apk`.

### Local build

Open the project in Android Studio or run with Gradle 8.9 + JDK 17:

```bash
gradle assembleRelease \
  -PversionName=1.0.0 -PversionCode=1 \
  -PreleaseStoreFile=/path/release.jks \
  -PreleaseStorePassword=... -PreleaseKeyAlias=... -PreleaseKeyPassword=...
```

## Notes

- API base URL is set on first launch (`BaseUrlSetupScreen`) and can be edited later in Settings → Hệ thống; full links are stripped to the origin.
- Forum-only proxy endpoints need `xf_*` cookies. Open Settings → Forum → Đăng nhập forum; the WebView stores cookies for the TuiVoz host and forwards them to `/api/v1/forum/*`, `/api/v1/support/*`.
- Native notifications removed (no push/polling).
- Memory safeguards: API JSON responses are capped at 16M chars; image/attachment downloads at 64 MB; data-image decodes at 8 MB with scaled bitmap decode; WebP conversion rejects >16M px; `BbCodeView` per-screen image cache capped at 96 drawables; editor bitmap cache evicted when last editor closes; embed WebViews isolated and destroyed on hidden page/STOP/dispose; Coil disk cache disabled so only the system-clearable `ContentCache` writes to disk.
- Be Vietnam/Cantarell/Segoe/SF/Roboto fonts bundled from TuiVoz web assets under `res/font/` and selectable in Settings.