# TuiVoz Android — Architecture & File Guide

Native Android client for the TuiVoz JSON API (`/api/v1/*`).
Package: `app.tuivoz`. Built with Kotlin, Jetpack Compose, Material 3, OkHttp, Coil.

The app only talks to the TuiVoz host. It never calls `voz.vn` directly; all forum access goes through TuiVoz proxy endpoints.

---

## 1. Build & run

- JDK 17
- Android SDK compile/target 35, min SDK 26
- Kotlin 2.0.21, AGP 8.7.3, Compose BOM 2024.12.01
- Gradle wrapper is not committed; GitHub Actions uses Gradle 8.9.
- No local Gradle build was run in this workspace; validate in Android Studio or CI.

Common commands (local):

```bash
gradle assembleRelease -PversionName=1.0.0 -PversionCode=1 \
  -PreleaseStoreFile=/path/release.jks \
  -PreleaseStorePassword=... -PreleaseKeyAlias=... -PreleaseKeyPassword=...
```

---

## 2. Architecture at a glance

```
MainActivity (Compose host + OAuth deep link)
  └─ TuiVozTheme (settings)
       └─ TuiVozRoot (session gate, header/nav chrome, screen stack)
            ├─ LoginScreen (web-style OAuth PKCE login / add account)
            ├─ Home / Forum / Thread / Search / Alerts / DM / Lists / User screens
            └─ Settings / ForumLogin

TuiVozApp (Application)
  ├─ AppGraph (manual dependency graph)
  │    ├─ Prefs (non-secret SharedPreferences)
  │    ├─ SecureSessionStore (Android Keystore AES/GCM token)
  │    ├─ TuiVozApi (all /api/v1 calls, OkHttp, RAM page cache)
  │    ├─ AppState (session, accounts, unread counts)
  │    ├─ AuthRepository (PKCE login/exchange)
  │    ├─ CatalogRepository (in-memory nodes/smilies/reactions)
  │    ├─ SettingsStore / FilterStore / StickerStore (StateFlow + JSON)
  │    └─ ...
  └─ ...
```

### Startup flow

1. `TuiVozApp.onCreate()` creates `AppGraph`.
2. `MainActivity.onCreate()` captures `vozma26://oauth` deep links and `voz.vn/t/...` app links.
3. `TuiVozRoot` checks `graph.prefs.hasBaseUrl`. On first launch (no saved TuiVoz host), `BaseUrlSetupScreen` asks for the TuiVoz link/domain; `normalizeTuiVozBaseUrl()` strips path/query/fragment to the origin (e.g. `https://tuivoz.vercel.app`) and saves it.
4. `TuiVozRoot` calls `graph.appState.refresh(silent = true)`.
   - No token → session `loaded = true`, `loggedIn = false` → guest home (unless user opens login).
   - Token exists → `GET /api/v1/auth/status` fills `me`, `accounts`, then `refreshUnread()`.
5. Guest mode bypasses login; login-only screens prompt for login. `LoginScreen` matches TuiVoz web: block header, numbered OAuth steps, primary button, error box; when opened from the account menu it renders the web `Thêm tài khoản voz.vn` variant.
6. Settings are applied by `TuiVozTheme` via `CompositionLocal`s:
   - `LocalTuiVozColors`
   - `LocalUiScale` (`uiSize / 100f`)
   - `LocalPostScale` (`postSize / 100f`)

### Navigation

`Screen` sealed class in `feature/Navigation.kt`; `TuiVozRoot` owns a simple back stack (`List<NavEntry>`). Back button pops; header/nav items reset to root screens. When a new screen is pushed, the current screen stays visible while the next screen is composed and loads in the background; the swap happens once the next screen calls `ScreenReadyWhen(true)` (loading finished or error shown), avoiding blank loading flashes. `pop()` swaps back immediately to keep back navigation instant. Shortcut and deep-link URLs are parsed by `feature/NavLink.kt` (`resolveNavTarget`), which mirrors TuiVoz web routes. Deep links from custom shortcuts (`/f/...`, `/t/...`, `/s/...`, `/new`, `/search`, `/direct-messages`, `/alerts`, `/bookmarks`, `/watched`, `/cai-dat`) are handled in `openShortcut`.

Android app-link deep links (`MainActivity` + manifest intent filter for `voz.vn`/`www.voz.vn` `/t/` URLs) open in-app:
- Thread post link `https://voz.vn/t/<slug>.<threadId>/post-<postId>` → thread page containing that post, scrolled to the post.
- Thread link `https://voz.vn/t/<slug>.<threadId>/` → thread page 1 at top.
- Thread page link `https://voz.vn/t/<slug>.<threadId>/page-<N>/` → thread page `N` at top.
- Thread page anchor link `https://voz.vn/t/<slug>.<threadId>/page-<N>/#post-<postId>` → thread page `N`, scrolled to the anchor post.
- `https://voz.vn/t/<slug>.<threadId>/unread` → first unread post via `/unread` resolution.
Deep links are pushed onto the navigation stack (not reset), so the Android back gesture returns to the screen where the link was opened. In-post links to `voz.vn`/TuiVoz routes (including `/t/...`, `/p/<id>`, `/goto/post?id=<id>`, `/posts/<id>`, and thread post anchors) are intercepted by `LocalLinkHandler` from `BbCodeView` and navigate in-app instead of launching a browser; non-matching hosts still open externally.
The OS shows the standard "open with" chooser because `voz.vn` does not host Digital Asset Links for this app.

---

## 3. Data & API layer

### `data/TuiVozApi.kt`

Thin OkHttp client for all `/api/v1/*` endpoints exposed by TuiVoz. Responsibilities:

- Base URL from `Prefs.baseUrl`, configured in first-run setup or Settings → Hệ thống (not on login screen).
- Headers: `Accept: application/json`, Vietnamese `Accept-Language`, browser `User-Agent`.
- Auth: `Authorization: Bearer <token>` when `auth = true`.
- Token rotation: reads `X-Voz-Session` response header and updates secure token.
- Forum proxy: adds `Cookie: xf_*...` when `forum = true`.
- Envelope parsing: unwraps `{ ok: true, data: ... }`; converts errors to `ApiException(code, message, status, details)`.
- GET query arrays use `key[]=...`; booleans use `1`/`0`.
- Multipart helpers for attachments and pik.vn upload.
- OAuth helpers: `/auth/pkce`, `/auth/authorize`, `/auth/exchange`, `/auth/status`, `/auth/switch`, `/auth/logout`.
- Endpoint groups: forums/threads/posts, attachments, conversations/messages, alerts, users/profile wall, search, analytics/media, forum proxy helpers (`keep-alive`, `session`, `support/beacon`, `support/sam-telemetry`).
- Thread page payloads (`thread(id, page)` and `threadPosts(id, page)`) are checked against the in-memory `PageRamCache` (LRU of the configured number of pages, default 5) before making a network request. The cache is keyed by API host + active account + thread + page; it is never persisted to disk. Mutations invalidate affected thread/post entries, and auth changes clear the cache. When the configured page count is exceeded, the least-recently-used page is dropped and reloads from the network (images may still use the disk cache).

All methods return a `JSONObject` (already unwrapped `data`).

### `data/Repositories.kt`

- `SessionState`: `loaded`, `loggedIn`, `me`, `accounts`, unread alerts/DM counts, error.
- `AppState`:
  - `refresh()` — auth status + account list + unread counts.
  - `refreshUnread()` — calls alerts/conversations with `unread = true`.
  - `switchAccount(userId)`, `logout(userId?)`.
  - `setFromAuthData()` after OAuth exchange.
- `AuthRepository`:
  - `startLogin()` → PKCE verifier/challenge/state stored in `Prefs`, returns TuiVoz-hosted authorize URL.
  - `completeLogin(code, state)` → validates state, exchanges code + verifier, stores rotated token, updates `AppState`.

### `data/CatalogRepository.kt`

Caches public catalogs in memory for the current session only (API JSON is never stored on disk):

- `/api/v1/nodes`
- `/api/v1/smilies`
- `/api/v1/reactions`

Cache keys separated per API base URL? No disk cache; memory cache is cleared when server changes via `invalidate()`.

### `data/Lookup.kt`

Small shared helpers used by screens:

- `TuiVozApi.findUserByName(input)` — exact match, then recommendations, then users.
- `searchIdFrom(payload)`, `threadIdFrom(payload)`, `conversationIdFrom(payload)` — tolerant ID extraction from response shapes.

### `core/Json.kt`

Safe JSON extensions used everywhere: `str`, `strOrNull`, `long`, `int`, `double`, `bool`, `obj`, `arr`, `objList`, `strList`, `stringMap`, `intMap`, `toJsonObjectList`, `toStringList`, `jsonOf`.

### `core/Models.kt`

Domain models parsed from API JSON:

- `User`, `Thread`, `Attachment`, `Post`, `Node`, `NodeCatalog` (`byId`, `children(parentId)`), `Smilie`, `Reaction`, `Pagination`
- `Alert`, `Conversation`, `ConversationMessage`
- `ProfilePost` (latest comments accepts object map or array), `ProfilePostComment`
- `ReactionUser`, `SearchResultRow`

### `core/Prefs.kt` & `core/SecureSessionStore.kt`

- `Prefs`: non-secret preferences (`base_url`, `forum_cookie`, worker counters).
- `SecureSessionStore`: AES/GCM encryption with key in Android Keystore; stores only session token in private SharedPreferences; removes corrupted ciphertext automatically.

### `core/AppGraph.kt`

Manual service locator shared by app and worker:

- `prefs`, `secure`, `api`, `settings`, `filters`, `stickers`, `appState`, `auth`, `catalogs`.
- `setForumCookies(map)` keeps only `xf_*` cookies joined as `k=v; k=v`.

---

## 4. Feature modules

### Authentication

- `feature/BaseUrlSetupScreen.kt` — first-run TuiVoz host setup; accepts bare domain or full link, shows normalized origin preview, saves to `Prefs.baseUrl`.
- `files/DeviceFiles.kt` — reusable Android Storage Access Framework module for JSON/text: `rememberSaveTextFile`, `rememberPickTextFile`, `rememberPickTextFiles`, `readTextFile`, `writeTextFile`, `displayFileName`, result types. Used by settings backup/restore and sticker export/import.
- `files/AttachmentFiles.kt` — generic Storage Access Framework module for attachment/arbitrary files: `rememberPickDeviceFile` (`OpenDocument`, returns `DeviceFile` bytes/name/MIME, used by editor attachment upload), `rememberSaveDeviceFile` (`ACTION_CREATE_DOCUMENT` per-file MIME), `rememberSaveAttachment` (downloads `/api/attachment-download?id=...` via `TuiVozApi.attachmentDownload` only after user picks destination), `readDeviceFile`, `writeDeviceFile`, `safeFileName`, `mimeTypeForName`. Used by post/DM attachment rows so tapping a non-image attachment opens Android's save picker like JSON export, instead of an external browser. Editor upload now shares `rememberPickDeviceFile` instead of a private `GetContent` helper.
- `core/Url.kt` — `normalizeTuiVozBaseUrl()` strips path/query/fragment and keeps scheme + host (+ non-default port).
- `feature/LoginScreen.kt` — web-style OAuth login screen (no base URL input) via in-app WebView (`webview/OAuthWebViewScreen.kt`), guest mode, and `Thêm tài khoản voz.vn` variant matching TuiVoz web.
- `webview/WebView.kt` — shared `BaseWebViewScreen` (common WebView settings, toolbar `Đóng`, error retry, WebView history back, per-account/guest profile wiring).
- `webview/OAuthWebViewScreen.kt` — WebView for TuiVoz-hosted OAuth; intercepts `vozma26://oauth` redirects and saves per-account WebView cookies/localStorage.
- `webview/WebProfiles.kt` — isolates cookies + localStorage per account: clears WebView data before/after sessions, restores account profile, captures profile on page finish/callback, deletes profile on logout; guest forum profile uses slot `0`.
- OAuth callback handled by `OAuthWebViewScreen` → `MainActivity`/`TuiVozRoot` (`vozma26://oauth`).
- `feature/ForumLoginScreen.kt` — `BaseWebViewScreen` opening `<baseUrl>/forum/login/` with the account (or guest) WebView profile; `WebProfiles` captures `xf_*` cookies for forum proxy endpoints.

### Forum & threads

- `feature/HomeScreen.kt` — node tree, categories/nested categories, node row metadata, refresh.
- `feature/ForumScreen.kt` — forum thread list, sub-forums, search-forum variant, create-thread entry, pagination, filters applied.
- `feature/ComposeScreens.kt` — create thread screen (title, optional prefix chips, rich editor, attachment key context `node_id`).
- `feature/ThreadScreen.kt` — thread detail:
  - thread header (watch toggle, moderation menu, pagination)
  - posts with filters, reactions, bookmark, quote/reply, edit/delete/report/warn
  - quick reply editor, mark-read on unread thread
  - reactor list and moderation dialogs via `ThreadDialogs.kt`
- `feature/ThreadDialogs.kt` — report, warn, reactor list, thread menu, edit/move/delete dialogs.
- `ui/components/ThreadRow.kt` — thread row styling + `FilteredContent` wrapper (hide/reveal, delete, highlight).

### Search, alerts, DM, lists, users

- `feature/SearchScreen.kt` — search form (keywords OR member, post/thread type, date/relevance order) + results screen with pagination and filters.
- `feature/HeaderMenus.kt` — top-bar preview menus mirroring TuiVoz web header menus:
  - Hộp thư: first 6 conversations, avatar links to member, row opens conversation and marks visible unread conversations read, footer "Xem tất cả hộp thư" → `Screen.Dms`.
  - Thông báo: first 6 alerts (unread first, newest first), reaction-alert title with inline reaction image, row opens target and marks that alert read, circle/check-circle toggle marks read/unread and reorders, footer "Xem tất cả thông báo" → `Screen.Alerts`.
  - Tìm kiếm: quick keywords/member form, runs the same search flow as `SearchScreen`, links "Tìm kiếm nâng cao…" (opens `baseUrl + /forum/search/`) and "Trang tìm kiếm" → `Screen.Search`.
  - Guest: Hộp thư/Thông báo show "Đăng nhập để xem" link; menus close when top chrome auto-hides.
- `feature/AlertsScreen.kt` — alerts list, mark one/all read, deep navigation to post/profile post/profile post comment/conversation/user.
- `feature/DmScreen.kt` — conversation list, new conversation dialog, conversation detail, reply/edit, leave conversation, attachments.
- `feature/ListsScreens.kt` — bookmarks and watched threads.
- `feature/UserScreen.kt` — member profile header/stats, profile wall posts, create wall post/comment, DM from profile, profile post detail screen.

### Settings

`feature/SettingsScreen.kt` is a small shell with tab chips; tabs are split by concern:

- `SettingsDisplayTabs.kt`
  - `AppearanceSettingsTab` — theme, font, post/UI font scale sliders.
  - `SystemSettingsTab` — TuiVoz API host (`Link TuiVoz`, normalized and saved), infinite scroll, data saving, embed playback, cache manager (`Quản lí bộ nhớ tạm` with *Bật lưu bộ nhớ tạm* default, retention days default 7, max MB default 1000; *Tắt lưu bộ nhớ tạm* clears disk cache and uses memory only; API JSON is never written to disk), RAM manager (`Quản lí bộ nhớ ram`, *Số lượng trang lưu trong bộ nhớ ram* default 5; thread page API payloads kept in an in-memory LRU and trimmed when limit changes), banned users, full numbers, feature switches, anonymous mode/mimic.
- `SettingsToolsTabs.kt`
  - `ShortcutsSettingsTab` — add/reorder/delete nav shortcuts.
  - `FiltersSettingsTab` — filter list, enable/reorder/edit/delete + `FilterEditorDialog`.
  - `StickersSettingsTab` — embeds web-style sticker manager: album rows (preview, badge, checkbox, reorder, rename/edit, export JSON, delete), inline Imgur/local/import forms, recent sticker preview, album editor modal.
  - `ForumSettingsTab` — forum cookie status, keep-alive, session, beacon, SAM telemetry, advanced search link.
- `SettingsDataTabs.kt`
  - `BackupSettingsTab` — backup/restore JSON via reusable `files/DeviceFiles.kt` picker module, covers settings, filters, albums, recent stickers.
  - `AccountSettingsTab` — account switch/logout.
- `SettingsWidgets.kt` — `SectionTitle`, `OptionRow`, `SettingSwitch`, `SizeSlider`, `CacheNumberRow`.
- `feature/FilterEditorDialog.kt` — web filter editor port: scopes, actions, color presets, join modes, conditions, URL rules, validation.
- `feature/StickerManagerScreen.kt` — `StickerManagerPanel` composable (no route) rendered inside Settings → Sticker; shared `ReorderButton`, shared JSON parse/serialize helpers.

### UI components

- `ui/components/Common.kt` — `Block`, `TvButton`, `LoadingBox`, `ErrorBox`, `EmptyBox`, `Avatar`, `TvImage`, `PaginationBar`, `ReorderButton`, `toast`, `openUrl`, `parseHexColor`, `UserBadges`, `tvColors`, `uiSp`. `UserBadges` renders `User.banners` (`text`, `background`, `color`) like web `lib/userBadges.js`, with the `tayto` background override `#dfe7f6` and default foreground `#23497b`.
- `ui/components/PostCard.kt` — TuiVoz-style post card (dates/numbers via `Fmt`, images via `Fmt.postImageUrl`). Shows `userTitle` and user badges (`UserBadges`, matching web post `message-userMeta`). Inline body images (including quotes/spoilers) and image attachments share the web-style `GalleryOverlay` lightbox (counter, swipe, double-tap/buttons zoom, download to Downloads/TuiVoz); signature images are excluded. Non-image attachments ("Tệp đính kèm" `.zip`, `.apk`, ...) use `rememberSaveAttachment`: tap opens Android save picker, then downloads through the API and writes to the chosen URI. When `reactorNames` setting is on and data saving is off, posts with reactions show the web `reactionsBar` strip below the action bar: distinct reaction icons, up to 6 usernames (tap opens profile), "và N người khác", tap strip opens full reactor dialog. Each post scrapes `/api/v1/posts/{id}/reactions` once lazily (ThreadScreen `reactorStrips` cache, invalidated on react).
- `data/BannedUsers.kt` + `ui/components/BannedMark.kt` — mirror web `lib/bannedUsers.js` for `bannedUsers` setting. Checks `/api/v1/users/{id}/profile-posts` (XenForo API) and marks banned only when upstream returns error code `this_users_profile_is_not_available`; `member_limits_viewing_profile` counts as not banned; other errors (including 429 throttle) stay uncached. Verdicts cached 7 days in memory only (not stored on disk). Modes: `off` no calls, `smart` only on member card/profile, `all` bulk for visible usernames whose payload doesn't already prove a visible profile (`is_staff` false and `can_view_profile`/`can_view_profile_posts` both false). Strikethrough applies to post authors, thread starters, profile header, wall posts/comments, and member card shows "Tài khoản đã bị ban".
- `ui/components/Form.kt` — shared `tvFieldColors()`, `TvTextField`, `ChoiceChip`, `TvDropdown`.
- `ui/components/BbCodeView.kt` — HTML rendering via `TextView` + `Html.fromHtml` with custom Coil `ImageGetter`; image proxy/attachment URL resolution; sized `[IMG width/size]` image blocks; BBCode fallback from `BbCode.fallbackHtml`. Post image taps open `GalleryOverlay` (all body images in order, `enableGallery = false` for signatures), matching web `ui/lightbox.js`. When `imageDownload` setting is on, large post images (not signatures/smilies/unfurl) get a top-right download button that saves to Downloads/TuiVoz (static WebP converted to JPG; attachment filenames resolved via `/api/v1/attachments/{id}`). Gallery download button uses `ImageDownloader.downloadToDownloads` for both inline and extra attachments.
- `ui/components/GalleryOverlay.kt` — full-screen image lightbox matching web `ui/lightbox.js`: dark overlay, `1 / N` counter, prev/next buttons on wide screens, horizontal swipe, double-tap and toolbar zoom (1–6x), drag pan when zoomed, close via `×`/back, download button (`ic_download` → green `ic_check`, toast "Đã tải ảnh.") saving via `ImageDownloader`.
- `ui/components/AvatarStatic.kt` — mirrors web `lib/avatarStatic.js` for `staticAvatars`: sniffs avatar bytes via `/api/image-download?limit=65536` (GIF frame count, animated WebP `ANIM`/`ANMF`, APNG `acTL`), fetches full file only when animated, decodes first frame to Bitmap and caches per URL. `Avatar` swaps to that Bitmap when enabled and data saving is off; static avatars keep original URL. Disabled automatically under data saving.
- `ui/components/Editor.kt` — BBCode toolbar, gallery image picker (READ_MEDIA_IMAGES / READ_EXTERNAL_STORAGE) with pik.vn upload, visual editor mode toggle, preview toggle (`ic_ed_preview`) rendering the full BBCode via `BbCodeView` with the post's attachment map, attachment picker (`rememberPickDeviceFile` from `files/AttachmentFiles.kt`) / upload / delete, smilie/sticker insertion. `postAttachments` is passed to the visual editor and preview so `[ATTACH]` ids from the edited post or other loaded posts resolve like web's attachment registry (falling back to `/api/attachment-download?id=...`).
- `ui/components/EditorVisual.kt` — web-style visual editor using Android `EditText` + `ImageSpan`; renders `[IMG]`, resizable `[ATTACH]` attachment images (attachment map / fallback download URL; non-image attachments stay raw BBCode), stickers, and Voz smilie codes inline (cached bitmaps), selection overlay with dashed border/handles/badge, drag-to-resize and width dialog, source BBCode mode toggle. Resizing folds width/height back into the original tag via `BbCode.mediaBbcode` (`[ATTACH ...]id[/ATTACH]` preserves non-size attrs/id like web `sizedAttrs`) and clamps oversized images to the editor width.
- `ui/components/EditorPickers.kt` — smilie picker dialog (Voz-only catalog, 2x sharp thumbnails, prefetch) and sticker picker dialog (recent + albums).
- `ui/components/SmilieCache.kt` — bounded memory LruCache + system-clearable disk cache (`cacheDir/tuivoz_content_cache`, namespace `smilie`) + bounded background prefetch for Voz smilie bitmaps; resolves 2x URLs to 1x fallback and logical sizes. Metadata maps are capped and fetches are capped at 8 MB.
- `bbcode/BbCode.kt` — quote stripping, quote block, attachment/image BBCode, `mediaTags` IMG+ATTACH parser, `mediaBbcode` resized-tag writer, inline attachment IDs, full signature/BBCode → HTML fallback renderer (`[QUOTE]` author names, `[USER]`, `[ATTACH]` images incl. size hints, spoilers, tables, alignment, lists, code, media links).
- `bbcode/SmilieHtml.kt` — inline smilie-code → `img.smilie` HTML injection (same tokenizer/word-boundary rules as web `lib/smilies.js`, entity-aware offsets). Emits 2x data.voz.vn URLs with logical `#tv=WxH` marker stripped before HTML rendering; `BbCodeView` renders smilies through `SmilieCache` with fixed logical size so 2x bitmaps stay sharp without rendering twice as large.

### WebView

- `webview/WebView.kt` — `BaseWebViewScreen`: shared toolbar, error/retry row, back handling, WebView recycling. Accepts `profileAccountId` (real account) and `profileGuest` (signed-out forum session).
- `webview/WebProfiles.kt` — per-account cookie + localStorage isolation with generation guards; guest profile uses slot `0` and writes `prefs.forumCookie`.
- `webview/OAuthWebViewScreen.kt` — OAuth flow; intercepts `vozma26://oauth` and the HTTPS `/oauth-callback` proxy route.
- `webview/IsolatedWebView.kt` — no-storage WebView factory/destroy for post media embeds: JavaScript enabled, DOM storage/database/form data/autofill/HTML disk cache/file+content access/third-party cookies disabled (`cacheMode = LOAD_NO_CACHE`, disk cache and form data cleared on create and destroy), cookies globally suppressed while any embed is active (previous accept-cookie state restored), service-worker settings hardened via AndroidX WebKit while active and restored when last embed closes, main-frame navigation and non-http(s)/data/blob subresources blocked; destroy pauses/stops loading, clears clients/history/form data/cache/views and calls `destroy()`, then clears WebView form/auth database when last embed closes. No embed WebView is ever stored in `PageRamCache` or any long-lived state.
- `webview/EmbedWebView.kt` — reusable `EmbedWebView` + `EmbedHost`: loads sandboxed wrapper iframe HTML matching web `media.js` (`sandbox`, `referrerpolicy`, `allow`, `allowfullscreen`), fills assigned slot; creates WebView only when composable `active` + lifecycle STARTED, destroys on `active=false`/STOP/DESTROY/dispose. Settings → Hệ thống → *Embed trong bài viết* defaults to *Bấm để tải embed* (tap-to-load placeholder) with option *Luôn chạy embed*.

### Post media embeds

- `ui/components/BbCodeView.kt` parses `bbMediaWrapper` / `data-media-site-id`, standalone iframes, Facebook `.fb-video`, Wiki `[MEDIA]` fallback divs, and Douyin direct/short anchors. Supported: YouTube/YouTube-nocookie, Vimeo, Dailymotion, Facebook, Spotify, SoundCloud, TikTok, Douyin, X/Twitter, Reddit, Imgur (sizes match web `media.css`), Flickr oEmbed via `/api/v1/oembed`, and Douyin short-link resolve via `/api/v1/douyin`. Unbuildable embeds fall back to source links.
- The *Embed trong bài viết* setting (Hệ thống) defaults to *Bấm để tải embed* (placeholder requires a tap before creating the WebView) and can be switched to *Luôn chạy embed* (loads immediately). It applies to all WebView embed types, including Douyin short links. Flickr oEmbed loads as a normal image.
- `LocalScreenActive` (`ui/components/Common.kt`, provided by `feature/TuiVozRoot.kt` for hidden nav entries and pending page swaps) and lifecycle handling ensure hidden screens/page/thread/app background destroy embed WebViews and free memory. `PageRamCache` only stores thread/post JSON payloads; no WebView or embed runtime object is ever cached.

### Memory and leak hardening

- `cache/PageRamCache.kt` — bounded in-memory LRU; uses request sequencing, mutation versions, stale-response rejection, and sibling invalidation after post/thread mutations. `ramPages` default 5, clamped 1–50.
- `cache/ContentCache.kt` — disk cache in `applicationContext.cacheDir/tuivoz_content_cache` (system-clearable); TTL/size pruning, atomic writes, bounded 64 MB reads/writes, 16 MB memory fallback LRU. API JSON is never stored on disk.
- `cache/ContentCacheImageFetcher.kt` — Coil disk cache disabled globally; images fetched through `ContentCache` or memory-only fallback; streaming response cap 64 MB.
- `ui/components/BbCodeView.kt` — image cache is per-composition, capped at 96 drawables and cleared when screen is inactive; HTML image loading uses application context, rejects data images > 8 MB, and data-image decodes use scaled `ImageCodec` (max 1280 px); detached views are ignored.
- `ui/components/GalleryOverlay.kt` — data-image decode guarded at 8 MB and scaled to 1920 px.
- `ui/components/ImageDownloader.kt` — downloads run on IO and return false on network failure; WebP conversion checks dimensions/pixels (max 16M px) before decode; data images capped at 16 MB.
- `ui/components/EditorVisual.kt` — shared daemon image pool, editor state disposal guards, bitmap cache eviction on last editor close, release clears backing bitmaps, data images scaled through `ImageCodec`.
- `ui/components/PostScreenshot.kt` — cache keeps at most 20 recent screenshots; export encodes defensively and recycles intermediate bitmaps.
- `webview/WebView.kt` — disposal stops loading, clears clients/history/form data/cache, removes the view and destroys the WebView.
- `webview/IsolatedWebView.kt` — embed WebView teardown clears clients/history/form data/cache and clears WebView form/auth database when the last embed closes.
- `ui/components/SmilieCache.kt` — bounded memory cache and metadata maps, sampled 512 px decode, 8 MB fetch cap, bounded prefetch queue; catalog invalidation resets metadata, memory cache and weak catalog references.
- `bbcode/SmilieHtml.kt` — cached matcher holds a weak catalog reference and resets on catalog invalidation.
- `ui/components/AvatarStatic.kt` — animated avatar first-frame decode is capped to 512 px and oversized bitmaps are rejected.
- `ui/components/EditorVisual.kt` — removes its text watcher/callbacks on release, cancels active image downloads, clears drawable callbacks, evicts cached bitmaps when the last editor closes.
- `ui/components/Editor.kt` — undo/redo history is capped at 100 entries and a 2M-character budget.
- `ui/components/BbCodeView.kt` — per-composition image cache is cleared when screen deactivates or composition disposes; detached views are ignored.
- `ui/components/PostCard.kt` — screenshot bytes are cleared when the post composition is disposed.
- `feature/*.kt` — coroutine actions rethrow `CancellationException` so disposed screens do not mutate state or show stale toasts; long-running UI callbacks use application context.
- `cache/ContentCache.kt` — entry reads preallocate the payload from file length instead of growing an intermediate stream buffer.
- `ui/components/ImageDownloader.kt` — WebP conversion decodes RGB_565 to cut conversion peak memory; dimension guard remains 16M px.
- `ui/components/Common.kt` — `TvImage` data-image guard (8 MB) with scaled decode; all Coil requests use application context.
- `data/TuiVozApi.kt` — JSON responses capped at 16M chars; image/attachment downloads capped at 64 MB.
- `stickers/StickerServices.kt` — reads/uploads capped (16 MB raw image, 12 MB upload, 16K px guard); bitmaps recycled after encoding.
- `data/BannedUsers.kt` — bounded verdict cache (512 entries, TTL 7 days), in-flight coalescing, rate-limit toast once.
- `data/CatalogRepository.kt` — in-memory catalogs only; generation guards prevent stale writes after `invalidate()`.

### Shared helpers (use these instead of re-implementing)

- `core/Cookies.kt` — `parse`, `header`, `forumHeader` (xf_* only).
- `core/Formatters.kt` — `Fmt` dates (`timeAgo`, `postDate`, `joinDate`, `shortDate`, `fullDate`), numbers (`num`, `groupedVi`), `fileSize`, image URLs (`imageSrc`, `postImageUrl`, `attachmentViewUrl`, `avatarUrl`), data-URL helpers (`isDataImage`, `dataImageBase64`, `dataImageSubtype`).
- `stickers/ImageCodec.kt` — `decodeScaled`, `compressWebp`, `webpDataUrl`, `flattenOnWhite`.
- `data/Lookup.kt` — `findUserByName`, `parseProfileInput`, `resolveMimicUser`, search/thread/conversation ID parsing.
- `core/Json.kt` — `str`, `long`, `int`, `bool`, `obj`, `arr`, `objList`, `strList`, `stringMap`, `intMap`, `jsonOf`.
- `stickers/StickerModels.kt`, `filters/FilterModels.kt` — JSON parse/serialize helpers used by both stores and backup/restore.

### Settings / filters / stickers backend ports

- `settings/AppSettings.kt` — defaults, normalization, JSON round-trip, shortcut/mimic validation.
- `settings/SettingsStore.kt` — StateFlow-backed settings persistence + setter methods.
- `settings/Theme.kt` — `TuiVozColors` palettes (light, dark, Catppuccin Mocha), Material color scheme mapping, typography, font fallback, CompositionLocals.
- `filters/FilterModels.kt` — filter definitions/operators/scopes/actions, matching engine, wildcard/regex cache (thread-safe, nullable values supported), URL pattern rules, normalization/JSON.
- `filters/FilterStore.kt` — StateFlow-backed filter persistence, add/update/remove/enable/move/restore.
- `stickers/StickerModels.kt` — sticker image/album models, URL/album normalization, JSON, Imgur album ID parsing.
- `stickers/StickerStore.kt` — album/recent persistence, reorder, rename, image update, restore.
- `stickers/StickerServices.kt` — Imgur album import via TuiVoz API; local image-to-base64 (400px WebP, GIF passthrough); pik.vn image resize/compress/SHA-256/multipart upload.

---

## 5. Key behavior details

### OAuth

1. `POST /api/v1/auth/pkce` → verifier/challenge/state.
2. `GET /api/v1/auth/authorize?...` → TuiVoz-hosted URL.
3. WebView redirects to `vozma26://oauth?code=...&state=...`; app intercepts redirect and exchanges code.
4. `POST /api/v1/auth/exchange` with code + verifier → token.
5. Token stored encrypted; `X-Voz-Session` rotations update it.

### Forum proxy cookies

Forum-only endpoints (`/api/v1/forum/*`, `/api/v1/support/*`) need `xf_*` cookies. `ForumLoginScreen` loads `<baseUrl>/forum/login/`, waits for `onPageFinished`, flushes `CookieManager`, extracts `xf_*`, and stores them. `TuiVozApi.request(..., forum = true)` sends them as a `Cookie` header.

### Filters

Ported from web filter logic:

- Scopes: `posts`, `threads`, `custom`.
- Actions: `hide` (collapsed revealable row), `delete` (not rendered), `highlight` (border color).
- Conditions: username/register date/reaction score/message count/react ratio/post text/thread title/thread starter.
- Text modes: contains/wildcard/regex; numeric/date operators; AND/OR/custom join.
- Custom URL rules: plain/wildcard/regex against pathname.
- Applied in thread posts, forum/thread lists, search results, bookmarks, watched.

### Smilies / emoji / stickers / editor

- Smilies catalog cached from `/api/v1/smilies`; editor picker shows only Voz catalog smilies (`data.voz.vn` URLs) and inserts the first code. No client Unicode emoji row — removed to match the Voz-only picker.
- Picker thumbnails use the `image_url_2x` variant (web `srcset`/`sizes='24px'` equivalent), display at the smilie's logical Voz size capped at 32dp, and are cached in memory + disk via `SmilieCache` (prefetched when the dialog opens, so later opens/posts don't refetch).
- Post/message HTML: `bbcode/SmilieHtml.kt` mirrors web `lib/smilies.js` (`splitSmilieText`) — replaces smilie codes outside `a/code/pre/script/style` with `img.smilie` URLs (`data.voz.vn` only, 2x when available), after `normalizeHtml`/spoiler restore/`[IMG]` size pass, skipped inside existing `<img>`; `BbCodeView` fetches the cached catalog, registers fallback/size maps with `SmilieCache`, and reruns injection when it arrives. `HtmlImageGetter` renders smilies via `SmilieCache` at logical size (24/48dp from catalog) instead of Coil refetching or scaling 2x bitmaps double.
- Stickers: recent + albums stored locally; Imgur album import via `/api/v1/imgur/album/{id}/images`; local image albums resized to 400px and stored as base64 (matching web); pik.vn upload used when inserting base64 stickers into posts.
- Attachments: `POST /api/v1/attachments/key` → upload multipart → insert `[ATTACH]id[/ATTACH]`; delete calls `/api/v1/attachments/{id}?key=...`. Picking a local file uses `rememberPickDeviceFile` (`files/AttachmentFiles.kt`). Downloading `TuiVozApi.attachmentDownload(id)` calls `GET /api/attachment-download?id=...` with bearer session and returns raw bytes; UI wraps it with `rememberSaveAttachment` so Android's save picker chooses the destination (same UX as JSON backup export / sticker export).

### Settings & theme

Defaults mirror TuiVoz web: theme modes, fonts, 80–200% scales in 5% steps, infinite scroll, data saving, banned user mode, full numbers, feature toggles, anonymous mode/mimic, shortcuts, filters, stickers. Settings persist locally only. RAM page cache size (`ramPages`, default 5) is persisted with settings; its cached data lives only in memory and is lost when the app closes.

Data saving (`core/DataSaving.kt`, `DataSavingMonitor`) has three modes: `on` (always), `off`, and `auto`. Auto follows Android network state: active when the active network transport is cellular (4G/5G) or when Android's system Data Saver (`restrictBackgroundStatus`) is enabled; WiFi stays inactive. A `ConnectivityManager.NetworkCallback` updates `StateFlow` on network changes; a one-time toast fires on auto activation. While active: `TuiVozRoot` skips support beacons, avatars use the small (`s`) variant, and post/signature/quote images and attachment previews swap to `thumbnail_url` via `dataSavingSafeImageSrc` (plain 1x thumbnail, original opens on tap).

Mobile chrome follows TuiVoz web: edge-to-edge with status/navigation bar insets; navigation bar is transparent (contrast scrim disabled, transparent color) and hidden using `BEHAVIOR_DEFAULT` on Android 12+ (back gesture works on first swipe; re-hides when bars appear), transient swipe behavior on older versions. Top chrome always shows account/utility icons (account menu, mail, bell, search; login button when guest). Merged-shortcuts mode puts shortcuts on the same row as those icons; turning merged shortcuts off puts the VOZ logo on the account row and shortcuts on a separate row below it. With `autoHideChrome` the header rows and the breadcrumb row (`Diễn đàn › Chủ đề…`) are rendered as an overlay above the content and slide/fade out when scrolling down and back in when pulling up, without changing the content layout (screens reserve a constant top inset for the chrome so nothing jumps); an open account menu closes when the bar hides. Breadcrumb row above full-bleed blocks (14dp block gap, no mobile radius), outline node/header icons (`ic_comments`, `ic_search`, `ic_bell`, `ic_mail`, `ic_settings`), node rows without stats/description on phones, and stacked mobile post cards (avatar/name header above content).

Thread list/thread/editor/settings match TuiVoz web markup: orange breadcrumb `Tạo chủ đề mới` CTA, web thread row statuses (sticky/locked), transparent thread header on page background, compact pageNav, post action bar (report/edit/delete/reply/quote icons + reaction name/count), thread breadcrumb `Diễn đàn › <forum>` updated from the loaded thread and repeated at the bottom after the reply box, web-style quick-reply/edit editor toolbar (Font Awesome vectors from `editorTools.js`), attach/submit footer row, settings note/tabbed block with web tabs, radio option cards, toggle cards, size sliders, and form inputs. Launcher icon uses TuiVoz `voz-icon-512.png` on `#23497C` adaptive background; header logo uses the web `voz-lockup.svg` paths.

Fonts copied from TuiVoz web (WOFF2 converted to Android TTF/OTF under `app/src/main/res/font/`) and wired through `settings/Theme.kt` for Compose UI, text fields, editor, and post body TextView.

---

## 6. File tree

```
TuiVozAndroid/
├── .github/
│   └── workflows/
│       ├── android-debug.yml
│       └── android-release.yml
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/app/tuivoz/
│       │   ├── MainActivity.kt
│       │   ├── TuiVozApp.kt
│       │   ├── bbcode/
│       │   │   ├── BbCode.kt
│       │   │   └── SmilieHtml.kt
│       │   ├── cache/
│       │   │   ├── ContentCache.kt
│       │   │   ├── ContentCacheImageFetcher.kt
│       │   │   └── PageRamCache.kt
│       │   ├── core/
│       │   │   ├── AppGraph.kt
│       │   │   ├── Cookies.kt
│       │   │   ├── Formatters.kt
│       │   │   ├── Json.kt
│       │   │   ├── Models.kt
│       │   │   ├── Prefs.kt
│       │   │   ├── SecureSessionStore.kt
│       │   │   ├── Url.kt
│       │   │   └── WebProfileStore.kt
│       │   ├── data/
│       │   │   ├── CatalogRepository.kt
│       │   │   ├── Lookup.kt
│       │   │   ├── Repositories.kt
│       │   │   └── TuiVozApi.kt
│       │   ├── feature/
│       │   │   ├── AlertsScreen.kt
│       │   │   ├── BaseUrlSetupScreen.kt
│       │   │   ├── ComposeScreens.kt
│       │   │   ├── DmScreen.kt
│       │   │   ├── FilterEditorDialog.kt
│       │   │   ├── ForumLoginScreen.kt
│       │   │   ├── ForumScreen.kt
│       │   │   ├── HeaderMenus.kt
│       │   │   ├── HomeScreen.kt
│       │   │   ├── ListsScreens.kt
│       │   │   ├── LoginScreen.kt
│       │   │   ├── Navigation.kt
│       │   │   ├── SearchScreen.kt
│       │   │   ├── SettingsDataTabs.kt
│       │   │   ├── SettingsDisplayTabs.kt
│       │   │   ├── SettingsScreen.kt
│       │   │   ├── SettingsToolsTabs.kt
│       │   │   ├── SettingsWidgets.kt
│       │   │   ├── StickerManagerScreen.kt
│       │   │   ├── ThreadDialogs.kt
│       │   │   ├── ThreadScreen.kt
│       │   │   ├── TuiVozRoot.kt
│       │   │   └── UserScreen.kt
│       │   ├── filters/
│       │   │   ├── FilterModels.kt
│       │   │   └── FilterStore.kt
│       │   ├── files/
│       │   │   ├── AttachmentFiles.kt
│       │   │   └── DeviceFiles.kt
│       │   ├── settings/
│       │   │   ├── AppSettings.kt
│       │   │   ├── SettingsStore.kt
│       │   │   └── Theme.kt
│       │   ├── stickers/
│       │   │   ├── ImageCodec.kt
│       │   │   ├── StickerModels.kt
│       │   │   ├── StickerServices.kt
│       │   │   └── StickerStore.kt
│       │   ├── ui/components/
│       │   │   ├── BbCodeView.kt
│       │   │   ├── Common.kt
│       │   │   ├── Editor.kt
│       │   │   ├── EditorPickers.kt
│       │   │   ├── EditorVisual.kt
│       │   │   ├── Form.kt
│       │   │   ├── MemberCardPopup.kt
│       │   │   ├── PostCard.kt
│       │   │   ├── PostScreenshot.kt
│       │   │   ├── SmilieCache.kt
│       │   │   └── ThreadRow.kt
│       │   ├── webview/
│       │   │   ├── WebView.kt
│       │   │   ├── OAuthWebViewScreen.kt
│       │   │   ├── WebProfiles.kt
│       │   │   ├── IsolatedWebView.kt
│       │   │   └── EmbedWebView.kt
│       │   └── res/
│           ├── drawable/
│           │   ├── ic_bell.xml
│           │   ├── ic_comments.xml
│           │   ├── ic_launcher_foreground.xml
│           │   ├── ic_mail.xml
│           │   ├── ic_search.xml
│           │   ├── ic_settings.xml
│           │   └── voz_lockup.xml
│           ├── mipmap-anydpi-v26/
│           │   ├── ic_launcher.xml
│           │   └── ic_launcher_round.xml
│           └── values/
│               ├── colors.xml
│               ├── strings.xml
│               └── themes.xml
├── .gitignore
├── build.gradle.kts
├── docs.md
├── gradle.properties
├── LICENSE
├── README.md
└── settings.gradle.kts
```

---

## 7. GitHub Actions

### Push build (`android-debug.yml`)

- Triggers: push to `main`, manual `workflow_dispatch`.
- Decodes `ANDROID_KEYSTORE_BASE64` into `release.jks` (same release key as release workflow).
- Runs `gradle assembleRelease` with `-PreleaseStoreFile`/password/alias properties.
- Uploads a single universal APK as artifact `tuivoz-release-apk` (`Tuivoz.apk`).
- Sends APK to Telegram (`sendDocument`) using `TELEGRAM_BOT_TOKEN` and `TELEGRAM_CHAT_ID` secrets.

### Release (`android-release.yml`)

- Manual `workflow_dispatch` inputs: `version_name`, `version_code`.
- Decodes `ANDROID_KEYSTORE_BASE64` into `release.jks`.
- Builds `assembleRelease` with:
  - `-PversionName` / `-PversionCode`
  - `-PreleaseStoreFile` / `-PreleaseStorePassword` / `-PreleaseKeyAlias` / `-PreleaseKeyPassword`
- Builds a single universal APK (`app-release.apk`); no ABI splits.
- Renames it to `Tuivoz.apk` and publishes a GitHub Release tagged `v<version_name>` via `softprops/action-gh-release` (not an Actions artifact). Requires `contents: write` permission.

Required secrets:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

---

## 8. Coding conventions — reuse modules, keep code short

Rule: **do not re-implement what a shared module already does.** Before adding a helper, search `core/`, `stickers/`, `filters/`, `data/`, and `ui/components/` for an existing one.

- One implementation per behavior, in the lowest layer that can serve all callers (`core/` before `feature/`, `data/` before `ui/`).
- Keep Compose composables thin: parse/format/transform logic belongs in `core`/`data`, not inside `@Composable` bodies.
- Extract repeated UI patterns into a component in `ui/components` (e.g. `ReorderButton`, `PaginationBar`, `TvImage`) instead of copy-pasting a block per screen.
- Extract repeated screen scaffolding into a shared wrapper (e.g. `webview/BaseWebViewScreen` for all WebViews) rather than duplicating lifecycle handling.
- Constants, regexes and URL builders live in one file; never inline the same literal in several modules.
- Prefer an extension function on the type (`JSONObject.str`, `Fmt.*`) over a new free-standing function with the same body.
- Delete superseded code in the same change as the replacement — no parallel "old" and "new" implementations.
- Keep catches short: always rethrow `CancellationException`; do not swallow it in coroutine code.
- Delete unused imports, parameters, destinations and private helpers immediately; they are not kept "for later".

Quick lookup for existing helpers is in §4 → *Shared helpers*.

---

## 9. Verification performed

Because local Gradle/kotlinc builds are intentionally not run here, the project is checked statically:

- Kotlin delimiter balance across all source files (strings/comments stripped).
- Internal import resolution against package declarations.
- Unused import scan.
- Service method reference scan (`graph.api`, `graph.settings`, `graph.filters`, `graph.stickers`, `graph.catalogs`, `graph.appState`, `graph.prefs`).
- XML/resource files parsed.
- Manual review of each module and bug fixes during refactor:
  - `FilterEngine` regex cache now supports nullable compiled regex values safely.
  - `ProfilePost.latestComments` parses both object-map and array shapes.
  - `NodeCatalog.children()` shared instead of duplicated tree logic.
  - Catalog cache is in-memory only and invalidated on server change.
  - `PikUploader` SHA-256 hex formatting uses `Locale.US` and masks bytes.
  - Backup restore now restores recent stickers too.
  - First-run host setup strips pasted long TuiVoz links to their origin; host is editable later in Settings → Hệ thống.
  - Shared form colors/controls, editor pickers, settings tabs, thread dialogs, and lookup helpers extracted into focused files.
  - Cache and memory pass: page RAM cache race/invalidation fixes, bounded disk/RAM caches, Coil disk cache disabled, isolated embed WebView teardown, editor/thread/screenshot cleanup, data-image size guards and scaled decodes, bitmap recycle and streaming size caps across API, downloads, smilies, images, and sticker services. Build/test execution was unavailable in this environment (no Gradle wrapper/SDK), so changes were verified statically (delimiter balance, imports, call-site review).

---

## 10. Known limitations / notes

- Push notifications removed: no notification permission, no polling worker, no Android notifications.
- Forum proxy features require logging in through the in-app WebView to capture `xf_*` cookies. Each account has its own WebView cookies + localStorage profile, so adding an account opens a fresh WebView session and signing out removes that account's WebView data.
- Some web-only HTML proxy features (advanced search HTML, supporter `xfmg.php`, SAM telemetry UI) are only exposed as TuiVoz API calls/links, not full web pages.
- Bundled fonts converted from TuiVoz web WOFF2 files; selection applies to Compose UI, inputs, editor, and post body.
- API base URL is configurable; token/session state is tied to the current server.
- Sticker albums/recent persist per-web limits (`MAX_BASE64` 20M chars, `MAX_IMAGES` 500, `MAX_RECENT` 30) inside `SharedPreferences`; a user importing many large base64 stickers can still create large preference values. Per-item guards exist, but moving sticker payloads to files/DB would be required to strictly bound total storage.

---

## 11. Performance rules — do not regress Phases 0–3

The app must stay compliant with the completed parts of `PERFORMANCE_PLAN.md` (Phases 0–3). Any new code must follow these rules.

### 11.1 Regexes — never compile inside a hot path

- Never write `Regex("...")` inside a `@Composable`, a `Modifier`, a draw/layout callback, a list item, or a per-call function that runs on the main thread.
- Static patterns go in a top-level `private val NAME_RE = Regex("...")` in the same file (or the shared owner file). Examples: `BbCode.kt`, `BbCodeView.kt`, `EditorVisual.kt`, `Editor.kt`, `Common.kt`, `Formatters.kt`, `ImageDownloader.kt`, `FilterModels.kt`, `NavLink.kt`, `Lookup.kt`, `Url.kt`, `TuiVozApi.kt`, `StickerModels.kt`, `StickerStore.kt`, `AppSettings.kt`, `ListsScreens.kt`, `SearchScreen.kt`, `FilterEditorDialog.kt`, `StickerManagerScreen.kt`, `AttachmentFiles.kt`, `ContentCache.kt`, `AppUpdater.kt`.
- Dynamic patterns (tag names, user filter rules, smilie lists) must use a cache:
  - `ConcurrentHashMap<String, Regex>` + `getOrPut` — e.g. `attrRegex(name)`, `tagCloseRegex(tag)` in `BbCodeView.kt`, `editorCloseTagRe` in `EditorVisual.kt`, `sigAtomicCloseRe` in `BbCode.kt`.
  - `FilterEngine.regexCache` for filter regexes; `SmilieMatcher` is cached per smilie list via `smilieMatcherFor(smilies)` — do not rebuild the alternation regex on each editor pass.
- Only genuinely per-invocation pattern builders (`FilterEngine.urlRegex` / `wildcardRegex`, `SmilieMatcher` / `SmilieHtml.matcher`) may call `Regex(...)` at runtime.

### 11.2 Image loads must not re-run `Html.fromHtml`

- `HtmlTextView.render()` has no `force` parameter and must not be re-invoked when a remote image finishes loading.
- `HtmlImageGetter` updates the existing `RemoteDrawable` in place (`setLoaded`, `fit`), re-sets the current text as `SpannableStringBuilder(current)` (preserving spans), and calls `requestLayout()`. Do not add an `onImageLoaded` callback that triggers a full re-parse.
- Keep image decode widths bounded (see Phase 1: `HtmlImageGetter`, `PostImageBlock`, `GalleryOverlay` pass a width to Coil; `ImageRequest` is remembered and `rememberAsyncImagePainter` is used instead of `SubcomposeAsyncImage`).

### 11.3 Compose stability

- Models in `core/Models.kt` must be Compose-stable: **never add `raw: JSONObject?`** (or any mutable/`JSONObject`/`JSONArray` field) back to `User`, `Thread`, `Post`, `Node`, `Alert`, `Conversation`, `ConversationMessage`, `ProfilePost`, `ProfilePostComment`. Parse needed fields explicitly in `from(...)` and add a typed field instead.
- Do not call `collectAsState()` on the whole `graph.settings.settings` flow inside composables. Use the per-value selectors in `settings/SettingsSelectors.kt` (`rememberFullNumbers()`, `rememberProxyImages()`, `rememberImageOptimize()`, `rememberPostScreenshot()`, `rememberImageDownload()`, `rememberStaticAvatars()`, `rememberReactorNames()`, `rememberEmbedPlayback()`, `rememberInfiniteScroll()`, `rememberAnonHideReply()`, `rememberDataSavingMode()`, `rememberBannedUsersMode()`, `rememberTempCacheKey()`), or add a new selector there using `selectSetting { … }` (`map { … }.distinctUntilChanged()`).
- Whole-settings `collectAsState()` is allowed only in `MainActivity.kt`, `TuiVozRoot.kt` (theme), `SettingsDataTabs` / `SettingsDisplayTabs` / `SettingsToolsTabs`, and `UpdateUi.kt` (settings UI).
- Derived values (e.g. `postAttachments` from `posts` in `ThreadScreen.kt`) must be `remember`ed, not recomputed every recomposition.

### 11.4 Thread state — patch locally, don't reload everything

- After reply, edit, thread update/move, react, bookmark: patch the local list/state from the API response (`Post.from(created.obj("post"))`, `Pagination.from(created.obj("pagination"))`, `Thread.from(res.obj("thread"))`) with local `copy` fallbacks. Do not call `reloadCurrent()` for mutations that already return the updated object.
- `Post.from` / `Thread.from` return `null` when `post_id == 0` / `thread_id == 0`, so always keep the `copy` fallback.

### 11.5 Startup & main-thread I/O (Phase 1)

- No disk or network I/O on the main thread during launch or navigation: legacy cleanup, cache configure, update cleanup, image action file/MediaStore writes run on `Dispatchers.IO` (UI-only work on `Dispatchers.Main`).
- `FilterStore`, `StickerStore`, `BannedUsers` stay lazy in `AppGraph`; `checkOnLaunch()` waits for the first frame in `TuiVozRoot`.
- Sliders keep the drag value locally and persist on `onValueChangeFinished`; `SettingsStore.save()` normalizes/serializes once.
- Do not add back removed dependencies (`material-icons-extended`, `androidx.browser`, `lifecycle-viewmodel-compose`, `ui-tooling-preview`); use `ic_error_outline.xml` or the existing shared components.

### 11.6 Build and profile generation (Phase 0 and Phase 3)

- CI builds the release variant; local Gradle is not run in this project workflow. Keep the existing release-only build setup, with no debug build type, `StrictMode` debug configuration, Compose compiler reports, or `ui-tooling`.
- `:baselineprofile` is an instrumentation-only module using AndroidX Baseline Profile and Macrobenchmark libraries to collect profiles. It is not packaged as an app and does not create a second APK.
- `app` owns the Baseline Profile plugin configuration, `androidx.profileinstaller`, and the `baselineProfile(project(":baselineprofile"))` dependency. Keep `saveInSrc = true`, `dexLayoutOptimization = true`, and automatic generation disabled for normal builds.
- Generated release profile source files belong under `app/src/release/generated/baselineProfiles/` and ship in the same release APK.
- Regenerate profiles using the manual `.github/workflows/baseline-profile.yml` workflow after major startup/navigation/UI changes. It runs the API 35 emulator journey (Home → scroll → open “Đăng nhập” → “Đăng nhập với voz.vn” → WebView → “Đóng” → return to guest Home → “Điểm báo” → “Hướng dẫn điểm báo” thread → scroll to the end and next page when available → Search → open the supplied app link for thread 1248275 → scroll to and tap “Bấm để tải embed” to exercise its WebView → open thread 682181 by app link → scroll to “Sau ›” and open page 2) and commits changed generated files with `[skip ci]`; GitHub Actions must permit the workflow token to push.- The workflow needs no release signing secrets. Do not add Macrobenchmark result/verification jobs unless the performance plan is explicitly expanded.
- The generator uses the EditText class and visible labels to locate controls; keep those user-facing labels stable where practical.
- Verify source/config changes statically (delimiter balance, imports, call sites) as described in §9. Actual profile generation is validated when the manual CI workflow runs on an emulator.
