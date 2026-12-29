# TuiVoz Android — Architecture & File Guide

Native Android client for the TuiVoz JSON API (`/api/v1/*`).
Package: `app.tuivoz`. Built with Kotlin, Jetpack Compose, Material 3, OkHttp, Coil.

The app only talks to the TuiVoz host. It never calls `voz.vn` directly; all forum access goes through TuiVoz proxy endpoints.

---

## 1. Build & run

- JDK 17
- Android SDK compile/target 37.1, min SDK 26
- AGP 9.4.1, Kotlin Compose plugin 2.5.0, Compose BOM 2026.12.00
- Gradle wrapper is not committed; GitHub Actions uses Gradle 9.6.1.
- R8 optimization is enabled for release (`optimization { enable = true }` in `app/build.gradle.kts`); R8 full mode is the default. Project keep rules live in `app/src/main/keepRules/*.keep`.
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
6. If a saved reading position exists (same TuiVoz host), `TuiVozRoot` applies *Xem tiếp Thread đang xem*: `Bật` starts on the saved `ThreadDetail` (with Home underneath for back), `Tắt` starts on Home and shows the dismissible 3-second bottom resume hint when *Hiển thị gợi ý xem tiếp* is turned on (default off). The saved position is read once at startup (thread, post, exact scroll offset) and written only from `MainActivity.onStop()`, on a background writer so the main thread never blocks.
7. Settings are applied by `TuiVozTheme` via `CompositionLocal`s:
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
- Forum cookie: sends `X-Forum-Cookie: xf_*…; voz_m=…` on every call (the TuiVoz edge scrapes voz with it when REST is blocked), plus `Cookie` on `forum = true`.
- Envelope parsing: unwraps `{ ok: true, data: ... }`; converts errors to `ApiException(code, message, status, details)`.
- GET query arrays use `key[]=...`; booleans use `1`/`0`.
- Multipart helpers for attachments and pik.vn upload.
- OAuth helpers: `/auth/pkce`, `/auth/authorize`, `/auth/exchange`, `/auth/status`, `/auth/switch`, `/auth/logout`.
- Endpoint groups: forums/threads/posts, attachments, conversations/messages, alerts, users/profile wall, search, analytics/media, forum proxy helpers (`keep-alive`, `session`, `support/beacon`, `support/sam-telemetry`).
- Thread page payloads (`thread(id, page)` and `threadPosts(id, page)`) are checked against the in-memory `PageRamCache` (LRU of the configured number of pages, default 5) before making a network request. The cache is keyed by API host + active account + thread + page; it is never persisted to disk. Mutations invalidate affected thread/post entries, and auth changes clear the cache. When the configured page count is exceeded, the least-recently-used page is dropped and reloads from the network (images may still use the disk cache).
- Requests use asynchronous OkHttp calls bound to coroutine cancellation (`Call.cancel()` when the coroutine is cancelled), and API responses are read with a 16 Mi-character cap before JSON parsing. `AppGraph` owns the shared `NetworkClients` connection pool used by API, image, preview, smilie, and updater clients.

All methods return a `JSONObject` (already unwrapped `data`).

### `data/Repositories.kt`

- `SessionState`: `loaded`, `loggedIn`, `me`, `accounts`, unread alerts/DM counts, error.
- `AppState`:
  - `refresh()` — auth status + account list + unread counts.
  - `refreshUnread()` — calls alerts/conversations with `unread = true`; overlapping refreshes are dropped via a `Mutex.tryLock()` guard instead of issuing duplicate requests.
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

Cache keys separated per API base URL? No disk cache; memory cache is cleared when server changes via `invalidate()`. Concurrent loads for the same catalog are coalesced with per-catalog mutexes, and generation checks prevent a load started before `invalidate()` from repopulating the cache.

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
- `setForumCookies(map)` keeps `xf_*` + `voz_m` cookies joined as `k=v; k=v`.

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
  - `SystemSettingsTab` — TuiVoz API host (`Link TuiVoz`, normalized and saved), infinite scroll, data saving, embed playback, cache manager (`Quản lí bộ nhớ tạm` with *Bật lưu bộ nhớ tạm* default, retention days default 7, max MB default 1000; *Tắt lưu bộ nhớ tạm* clears disk cache and uses memory only; API JSON is never written to disk), RAM manager (`Quản lí bộ nhớ ram`, *Số lượng trang lưu trong bộ nhớ ram* default 5; thread page API payloads kept in an in-memory LRU and trimmed when limit changes), banned users, full numbers, feature switches, anonymous mode/mimic, and *Xem tiếp Thread đang xem* (`resumeThreadMode` default `off`; when `off`, sub-setting *Hiển thị gợi ý xem tiếp* default off shows a 3-second bottom toast “Xem tiếp thread đã xem” with a close `✕`; when `on`, the app reopens the last thread/page/post automatically). With both options off, the feature is completely disabled — no saved-position read at startup, no toast, no reading-position tracking, and no write on exit.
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
- `ui/components/BbCodeView.kt` — HTML rendering via `TextView` + `Html.fromHtml` with custom Coil `ImageGetter`; image proxy/attachment URL resolution; sized `[IMG width/size]` image blocks; BBCode fallback from `BbCode.fallbackHtml`. Mirrors web `lib/quotes.js` `restoreQuoteLinks`: raw BBCode `[QUOTE="name, post: id, member: ..."]` targets are parsed in order (after stripping `[code]`/`[php]`/`[html]`), matched against `blockquote.xfBb-quote` `data-name`, and prepended as `<a class="quote-source" href="/p/{id}/">` so tapping the quote author header jumps to the original post through the in-app `/p/` link handler. Post body `TextView` blocks use `setTextIsSelectable(true)` with `LinkMovementMethod` and `SPANNABLE` buffers, so long-press highlights text and offers Android's native copy action while links stay tappable. Post image taps open `GalleryOverlay` (all body images in order, `enableGallery = false` for signatures), matching web `ui/lightbox.js`. When `imageDownload` setting is on, large post images (not signatures/smilies/unfurl) get a top-right download button that saves to Downloads/TuiVoz (static WebP converted to JPG; attachment filenames resolved via `/api/v1/attachments/{id}`). Gallery download button uses `ImageDownloader.downloadToDownloads` for both inline and extra attachments.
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

- `core/NetworkClients.kt` — shared OkHttp base client (`standard`, `image`, `preview`, `updater`), reusing one connection pool; updater derives longer read/call timeouts from the shared base.
- `cache/PageRamCache.kt` — bounded in-memory LRU; uses request sequencing, mutation versions, stale-response rejection, and sibling invalidation after post/thread mutations. `ramPages` default 5, clamped 1–50.
- `cache/ContentCache.kt` — disk cache in `applicationContext.cacheDir/tuivoz_content_cache` (system-clearable); TTL/size pruning, atomic writes, bounded 64 MB reads/writes, weighted 16 MB in-memory LRU for enabled-cache hits and memory-only fallback; size scans/prunes are deferred and throttled off the fetch path. API JSON is never stored on disk.
- `cache/ContentCacheImageFetcher.kt` — Coil disk cache disabled globally; images fetched through `ContentCache` or memory-only fallback; streaming response cap 64 MB.
- `ui/components/BbCodeView.kt` — image cache is per-composition, capped at 96 drawables and cleared when screen is inactive; HTML image loading uses application context, rejects data images > 8 MB, and data-image decodes use scaled `ImageCodec` (max 1280 px); detached views are ignored.
- `ui/components/GalleryOverlay.kt` — data-image decode guarded at 8 MB and scaled to 1920 px.
- `ui/components/ImageDownloader.kt` — downloads run on IO and return false on network failure; WebP conversion checks dimensions/pixels (max 16M px) before decode; data images capped at 16 MB.
- `ui/components/EditorVisual.kt` — shared daemon image pool, editor state disposal guards, bitmap cache eviction on last editor close, release clears backing bitmaps, data images scaled through `ImageCodec`; inline editor image downloads/data URLs are capped at 16 MiB, longest decoded side at 1280 px, and decoded bitmaps over 48 MiB are rejected; visual `Spanned` content rebuilds only when BBCode/catalog/attachments/proxy/palette inputs change and editor emit callbacks are deduplicated.
- `ui/components/PostScreenshot.kt` — cache keeps at most 20 recent screenshots; export encodes defensively and recycles intermediate bitmaps.
- `webview/WebView.kt` — disposal stops loading, clears clients/history/form data/cache, removes the view and destroys the WebView.
- `webview/IsolatedWebView.kt` — embed WebView teardown clears clients/history/form data/cache and clears WebView form/auth database when the last embed closes.
- `ui/components/SmilieCache.kt` — bounded memory cache and metadata maps, sampled 512 px decode, 8 MB fetch cap, bounded prefetch queue; catalog invalidation resets metadata, memory cache and weak catalog references.
- `bbcode/SmilieHtml.kt` — cached matcher holds a weak catalog reference and resets on catalog invalidation.
- `ui/components/AvatarStatic.kt` — animated avatar first-frame decode is capped to 512 px and oversized bitmaps are rejected.
- `ui/components/EditorVisual.kt` — removes its text watcher/callbacks on release, cancels active image downloads, clears drawable callbacks, evicts cached bitmaps when the last editor closes.
- `ui/components/Editor.kt` — undo/redo history is capped at 100 entries and a 2M-character budget.
- `ui/components/BbCodeView.kt` — per-composition image cache is cleared when screen deactivates or composition disposes; detached views are ignored; parsed HTML blocks use a bounded 4 MiB LRU (HTML over 1,000,000 chars bypasses it), repeated remote image loads are deduplicated per URL, render keys avoid duplicate full-HTML strings, and TextView width repair is scheduled at most once per actual width change.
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

- `core/Cookies.kt` — `parse`, `header`, `forumHeader` (`xf_*` + `voz_m`; voz_m is what Cloudflare wants on `/t/*`).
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

Reading position (`core/ReadingPosition.kt`, `ReadingPositionStore`) is kept in memory while reading a thread (`ThreadScreen` reports the last visible post id, that post's real page number and the pixel offset, after the initial restore has been applied) and written to `Prefs` only from `MainActivity.onStop()` through a single-thread executor — never on every scroll, never during a configuration change, and never when the position did not change. `ThreadScreen` restores once per rendered screen from a target captured at restore time (`focusPostId`, else the `resumePostId` the root passes in); that state is `remember`-ed by thread/page/focus, so navigating to another page or another thread always resolves a fresh target instead of replaying the launch snapshot. On launch `TuiVozRoot` reads the saved position once: `resumeThreadMode = on` starts on `Screen.ThreadDetail(threadId, page, postId, resumeScrollOffset)` with Home underneath; `resumeThreadHint` defaults to `false`, so the toast is opt-in; with `resumeThreadMode = off` and `resumeThreadHint = true` the app starts on Home and shows the dismissible 3-second bottom toast. Opening a different thread again after the resumed one resolves live reading positions (or the newly read one), not the launch snapshot; back/reset/account switch/logout clears the in-memory position so the next launch does not reopen a thread the user already left.

Both resume options off (`resumeThreadMode = off` and `resumeThreadHint = false`, the default) fully disables the feature: `TuiVozRoot` skips the saved-position lookup, `ReadingPositionStore.launchResume(auto = false, hint = false, …)` never reads `Prefs` (no startup disk I/O), `ThreadScreen` does not subscribe to scroll/layout for position reporting, and the store's `enabled` flag makes `update()` and `persist()` no-ops, so `MainActivity.onStop()` does not schedule a write. Toggling the settings mid-session calls `ReadingPositionStore.configure(auto, hint)` from `TuiVozRoot` and starts/stops tracking immediately.

`rememberRestorableListState(ready, resetKey, restore)` takes a `restore` flag: thread views pass `focusPostId == null && !initialUnread` so a focus/resume scroll is never overwritten by the list-state restore of an older visit.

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
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── keepRules/
│       │   └── project-rules.keep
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
│       │   │   ├── NetworkClients.kt
│       │   │   ├── Prefs.kt
│       │   │   ├── ReadingPosition.kt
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

- Triggers: push to `main` for paths under `TuiVozAndroid/app/**`, or manual `workflow_dispatch`.
- Decodes `ANDROID_KEYSTORE_BASE64` into `release.jks` (same release key as release workflow).
- Runs `gradle assembleRelease` with `-PreleaseStoreFile`/password/alias properties (R8 optimization is enabled for the release build).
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

### Performance guardrails (do not regress)

Derived from the completed performance work (startup, lists, rendering, images, API, WebView/editor). Apply these rules whenever adding or rewriting a screen, component, cache, or request.

**Startup and navigation**
- Do not run legacy cleanup, filesystem scans, or migrations on the first-content path. Defer them to IO after the initial screen reports ready and session loading completes.
- Reading-position persistence is exit-only: keep the current thread/page/post/scroll offset in memory and write `Prefs` only from `MainActivity.onStop()` on a background executor (skip the write when unchanged, skip during configuration changes). Never write on scroll or recomposition; read the saved position once during root initialization so startup stays a single small prefs read.
- Apply cache settings synchronously from the loaded settings snapshot before collectors start; collectors should react only when cache-related settings change.
- Gate non-critical launch work (update checks, support beacons, background catalogs) on saved base URL + session state + active screen ready; defer at least one frame after first content.
- Keep root observation minimal; do not move broad settings/session reads without a composable boundary that preserves login, menus, and navigation. Gate side effects (beacon, unread refresh) instead of widening root reads.
- Keep OAuth WebView creation lazy; base URL setup must not start catalog loads before the host is saved.

**Compose lists and composition**
- Growing collections must use `LazyColumn`/`LazyVerticalGrid` with stable item keys and compact `contentType`; never render an unbounded `Column`/`Row` inside one item. Capped/reorderable lists still use keyed lazy layouts.
- Preserve item identity, row surfaces, separators, headers, and empty/loading/error states when converting to lazy.
- Use `rememberRestorableListState` for top-level scroll restoration; reset on screen/page reset keys and enter a ready state only after the list has data/error so restoration happens on the right frame. Pass `restore = false` when the screen performs its own scroll (focus post, resume position) so the two never fight. Reset chrome auto-hide state when a page becomes ready.
- Keep screen readiness (`ScreenReadyWhen`) and `LocalScreenActive` tied to real content/lifecycle state: hidden nav entries and pending page swaps must not compose active embeds, WebViews, or heavy side effects.
- Remember derived lists/strings against their source data; avoid recomputing filters, formatting, or block models per recomposition. Do not add speculative per-row caches without profiling.
- Settings consumers should observe only the setting values they use (distinct selectors); only settings editors that display multiple values should observe the full settings object.

**Rich content and media**
- Reuse `BbCodeView`'s bounded parse cache and per-composition image cache; do not reparse the same HTML in posts, quotes, signatures, or gallery extraction. Large HTML bypasses caching by design.
- Use structured render keys instead of concatenating/retaining duplicate full-HTML strings for change detection.
- Keep `FilterEngine` plain-text stripping cached in its bounded LRU keyed by post id + source text; invalidate/replace on edits and never strip BBCode on every filter evaluation.
- Attach `onGloballyPositioned` only while geometry is needed (e.g. screenshot enabled); clear stale bounds when disabled or disposed.
- Deduplicate in-flight remote image loads per URL; keep drawable/image caches bounded and evicted when screens deactivate or editors close.
- Collapsed content (e.g. signatures) should use a cached plain preview rather than a full nested renderer; expand only on demand.
- Create embed/WebView instances only while the screen/embed is active and lifecycle-resumed; stop and destroy on hidden, STOP, DESTROY, or disposal. Never cache WebView/embed runtime objects in `PageRamCache`.
- Avoid layout-repair loops: schedule a TextView width repair at most once per actual width change, and do not substitute content before initial measurement completes.

**Images and caches**
- Reuse the shared OkHttp connection pool/client factory in `AppGraph` for API, Coil, smilies, editor previews, and updater. Do not create independent pools; derive timeout-configured clients from the shared base.
- Size image requests to display constraints (Coil measured composable bounds, explicit avatar sizes, post/gallery width) so decoders do not allocate source-resolution bitmaps. Keep existing byte/dimension guards (data images, `ImageCodec`, 64 MB streams, 16M-char JSON).
- Resolve data-saving thumbnails before building an image request; never fetch an original when data saving requires a thumbnail.
- `ContentCache`: serve disk hits through the bounded weighted memory LRU, update known sizes incrementally, and keep full scans/pruning deferred and throttled off the fetch path. Clearing/disabling cache must evict memory and disk; API JSON is never written to disk.
- Keep smilie metadata registration identity-guarded and prefetch queue/visible-prefix bounded.

**Network and API**
- Coalesce concurrent catalog loads with per-catalog mutexes and generation guards; never let an invalidated in-flight load repopulate the cache. Forced refresh must still fetch.
- Drop overlapping unread refreshes (e.g. `Mutex.tryLock`) instead of issuing duplicate alert/conversation pairs.
- Check `PageRamCache` for thread/posts before network unless forced; include host + account + thread + page in keys. Mutate cached thread fields directly, invalidate affected/sibling entries on mutations, and clear on auth/account change. Never write API JSON to disk.
- Keep the 16 Mi-character API response cap and the JSON/error contract; `org.json` requires a full string, so do not add a second streaming parser just for performance.
- Use asynchronous OkHttp calls bound to coroutine cancellation (`invokeOnCancellation { call.cancel() }`) for screen-owned requests; do not block an IO thread waiting on the response. Background queued work (smilie prefetch, updater) is intentionally not cancelled when a picker/screen closes.
- Always rethrow `CancellationException`; bound all downloads/streams and parse inputs.

**WebView and editor**
- `BaseWebViewScreen` pauses/stops loading when hidden or backgrounded and resumes only when active + resumed; destroy on disposal. Keep profile preparation/capture tied to open/page-finished because cookie/localStorage persistence depends on it.
- Do not add hidden-screen or background WebView/embed work; create a WebView at most once per active screen/embed and release it as soon as it is inactive.
- Embed WebViews keep storage isolation and teardown rules; do not reintroduce global `WebViewDatabase` HTTP-auth cleanup on every last-embed teardown.
- Keep editor callbacks deduplicated: compare serialized BBCode with last emitted value before `onValueChange`; guard explicit operations, undo/redo, and visual/draft synchronization against duplicate callbacks.
- Bound editor image input (16 MiB download/data URL, 1280 px longest side, reject > 48 MiB decoded) and evict shared bitmap cache when the last editor closes.
- Rebuild visual `Spanned` content only when substantive inputs change (BBCode, smilie catalog, attachments, image-proxy setting, palette); selection/cursor changes must reuse spans.
- Smilie/sticker pickers prefetch only visible items, stay lazy, and respect `StickerRules` limits.

**Build, R8, and measurement**
- Keep release `optimization { enable = true }` in `app/build.gradle.kts`; do not disable R8 full mode (`android.enableR8.fullMode=false` is forbidden). Project keep rules live in `app/src/main/keepRules/*.keep`.
- Keep keep rules narrow: no package-wide `-keep` rules or reflection-based assumptions. The app parses JSON manually with `org.json` and uses no JNI/reflective serializers; add a rule only for a real reflection/resource-lookup need.
- Do not reintroduce Baseline Profile modules, plugins, `profileinstaller`, `profileable`, or profile-generation workflows; optimize in normal release builds.
- Before/after a performance-sensitive change, compare release builds on a device/emulator: cold/warm start via `adb shell am force-stop app.tuivoz` + `adb shell am start -W -n app.tuivoz/.MainActivity`, plus `dumpsys gfxinfo` frame timing and `dumpsys meminfo` after scroll/thread/image journeys. Do not add test-only semantics/tags to the UI for measurement.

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
  - Performance pass: shared OkHttp `NetworkClients` connection pool; catalog loads coalesced with per-catalog mutexes and generation guards; overlapping unread refresh suppression; async cancellable API calls; `PageRamCache` merged-POST reuse and field patching; `ContentCache` weighted memory LRU and throttled maintenance; bounded `BbCodeView` parse cache and in-flight image deduplication; editor callback deduplication, 16 MiB/1280 px/48 MiB image limits, and visual `Spanned` rebuild gating; visible-only smilie prefetch; WebView/embed lifecycle pausing and teardown; R8 release optimization with keep rules in `src/main/keepRules/`.

---

## 10. Known limitations / notes

- Push notifications removed: no notification permission, no polling worker, no Android notifications.
- Forum proxy features require logging in through the in-app WebView to capture `xf_*` cookies. Each account has its own WebView cookies + localStorage profile, so adding an account opens a fresh WebView session and signing out removes that account's WebView data.
- Scrape mode (voz REST blocked): `AuthRepository.completeLogin` forwards the pending WebView cookies to `/api/v1/auth/exchange`, which falls back to the forum session and returns a token whose account carries `forumCookie`; `401 scrape_*` errors no longer trigger `onSessionExpired`. Replying, reacting and DM replies work through the edge scrape; mark-read, search, bookmarks/watched, users and attachments still answer `scrape_unsupported` (501) and other writes `503`.
- Some web-only HTML proxy features (advanced search HTML, supporter `xfmg.php`, SAM telemetry UI) are only exposed as TuiVoz API calls/links, not full web pages.
- Bundled fonts converted from TuiVoz web WOFF2 files; selection applies to Compose UI, inputs, editor, and post body.
- API base URL is configurable; token/session state is tied to the current server.
- Sticker albums/recent persist per-web limits (`MAX_BASE64` 20M chars, `MAX_IMAGES` 500, `MAX_RECENT` 30) inside `SharedPreferences`; a user importing many large base64 stickers can still create large preference values. Per-item guards exist, but moving sticker payloads to files/DB would be required to strictly bound total storage.
