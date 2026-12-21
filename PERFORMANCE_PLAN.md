# TuiVoz Android — Performance Plan (No Baseline Profile)

Baseline Profile generation has been removed from the project: no `:baselineprofile`
module, no Baseline Profile plugin or ProfileInstaller dependency, no `profileable`
manifest flag, and no profile-generation workflow. Performance work now focuses on
runtime improvements that ship in normal release builds.

## Goals

- Reduce cold/warm startup time and first useful frame.
- Keep scrolling, thread rendering, image loading, and editor input smooth.
- Reduce avoidable network calls and main-thread work.
- Keep memory and WebView usage bounded.
- Make measurements repeatable in GitHub Actions without emulator profile runs.

## R8 app optimization

The release build must stay optimized with R8:

- AGP 9.3+ `optimization { enable = true }` enables code and resource
  optimization for release. Keep `proguard-rules.pro` for project-specific
  keep rules only. Both existing workflows (`android-debug.yml` and
  `android-release.yml`) run `assembleRelease`, so they exercise R8.
- R8 full mode is the default in AGP 8.0+ and must remain enabled. Do not add
  `android.enableR8.fullMode=false` to `gradle.properties`.
- The app parses JSON manually with org.json and has no reflective serializer,
  so avoid broad `-keep` rules. Add only narrow rules for actual reflection/JNI
  needs.
- Before changing a release build, inspect the merged R8 rules at
  `app/build/outputs/mapping/release/configuration.txt`, `mapping.txt`, and the
  R8 configuration analyzer output when AGP generates it; then test the release
  APK's critical journeys: login/OAuth, Home/Forum/Thread, Search, deep links,
  image loading, embedded WebView, editor, settings/backup, and updates.

## Measurement first

Before changing code, establish release-build baselines on a physical device or a
local emulator:

- `adb shell am force-stop app.tuivoz` then measure cold and warm start with
  `adb shell am start -W -n app.tuivoz/.MainActivity`.
- Collect frame timing while scrolling Home, Forum, Thread, Search results, and
  Settings → Stickers.
- Capture `adb shell dumpsys gfxinfo app.tuivoz reset` and
  `adb shell dumpsys meminfo app.tuivoz` before and after stress journeys.
- Record thread page load time and image count/cache hits for a 20-post thread.
- Exercise login/OAuth WebView, search, deep-link threads, embedded WebView
  click-to-load, attachments, and returning to Home.

CI can keep a release build and pull an APK artifact from the existing workflows.
Add timing instrumentation only where it helps compare before/after runs; do not
reintroduce profile generation or app semantics/test-tag requirements.

## Phase 1 — Startup and navigation shell (implemented)

1. **Move legacy cleanup off the first-content path: `core/AppGraph.kt`.**
   - Cache configuration applies synchronously from the already-loaded settings
     snapshot before the settings collector starts. Disk pruning is deferred until
     after the initial screen is ready; the collector only reacts when cache-related
     settings change.
   - Legacy preference and file cleanup is now started once, in the IO dispatcher,
     after the initial screen reports ready and session loading is complete. It no
     longer runs on every process start before the first screen settles.

2. **Measure and narrow root observation: `feature/TuiVozRoot.kt`.**
   - Root selectors/recomposition were reviewed. The root currently needs broad
     settings and session values for login, account menus, navigation shortcuts,
     and display identity; unread-count updates therefore remain visible to the
     shell. Avoid moving these reads without a composable boundary that preserves
     navigation and menu behavior. Phase 1 instead gates side effects on relevant
     state: support beacon runs only after the current screen is ready and remains
     cancelled/restarted as visible screen changes.

3. **Defer non-critical launch work: `feature/TuiVozRoot.kt` and `update/AppUpdater.kt`.**
   - Update checks now wait until the configured host, initial session, and first
     screen are ready, then wait one additional frame before checking. They no
     longer race the initial content load.
   - Support beacon likewise waits for the active screen's ready signal and runs
     only for an enabled, logged-in session with a forum cookie.

4. **Preserve first-run and login behavior.**
   - Base URL setup still does not start catalog loads before saving the host.
   - OAuth WebView creation remains lazy in the existing login flow.

**Validation:** compile and run the focused Android unit tests/build for the app;
exercise fresh setup, guest launch, signed-in launch, account switching, deep links,
and update/beacon triggers on a device or emulator. Keep before/after startup
measurements from the Measurement section.

## Phase 2 — Compose list and composition cost (implemented)

1. **Virtualize growing collections.**
   - `HomeScreen` remembers its catalog-derived block model and emits keyed lazy
     blocks; each block's node collection is bounded by the catalog category shape.
   - `ForumScreen` emits subforum, sticky/regular thread, and new-thread rows lazily.
     Thread rows use stable ids and content types; merged sticky/thread data is
     remembered. Adjacent thread rows have no artificial lazy spacing and retain
     their in-row divider; section spacing remains explicit.
   - Bookmarks/watched threads, search results, DM conversations/messages, alerts,
     user wall posts/profile comments, and Sticker Manager albums/recent stickers/
     album-editor images use lazy items or lazy grids with stable item keys and
     compact content types. Bounded popup previews remain capped and do not compose
     unbounded data.
   - Bookmark/search text preparation and Home block construction are remembered
     against their source data. Filter plain-text caching is covered in Phase 3.

2. **Preserve identity, layout, and scroll restoration.**
   - Lazy rows keep entity ids, explicit row surfaces, separators, headers, and
     existing empty/loading/error states. Reorderable sticker album/editor lists
     remain capped by domain limits and use keyed lazy layouts when large.
   - `rememberRestorableListState` retains first-visible item and offset across
     back navigation and resets on the existing screen/page reset keys. Forum page
     readiness also resets the chrome auto-hide state, so pagination cannot leave
     the top bar hidden.
   - Existing per-row date/filter calculations and callback captures were not
     given speculative caches; retain them unless profiling identifies a hot path.

3. **Keep settings updates and editors scoped.**
   - App screens that consume a single setting use the existing distinct-value
     selectors, preventing unrelated settings updates from invalidating those
     consumers. Settings editors that intentionally display/edit multiple settings
     continue observing their complete settings value while that settings tab is
     active; root observations remain broad where login, navigation, and account
     UI share the values.
   - List scroll-state restoration remains lifecycle-safe through the existing
     saveable state helper. Editor synchronization is handled in Phase 6 rather
     than duplicated here; rich-content rendering is handled in Phase 3.

**Validation:** no build or tests were run (per request). Editor diagnostics were
checked for the Sticker Manager changes. Device/emulator validation remains needed
for scrolling nested sticker collections, reorder/remove actions, separators,
filtering, empty/loading/error states, pagination, and back-navigation restoration.

## Phase 3 — Thread and rich content rendering (implemented)

1. **Reuse parsed HTML blocks.**
   - `BbCodeView.kt` now has a bounded 4 MiB LRU cache for parsed HTML blocks,
     shared by post bodies, nested quotes/spoilers, and gallery extraction. Entries
     are keyed by the full normalized HTML, so edits naturally use a new entry;
     exceptionally large HTML bypasses the cache.
   - `PostCard` continues to pass its prepared HTML to `BbCodeView`; both body
     rendering and gallery extraction now reuse the same parse-cache result.

2. **Reduce duplicate render-key storage.**
   - `HtmlTextView` uses a structured render key (HTML plus render inputs) instead
     of constructing and retaining a second concatenated full-HTML string on every
     update. Equality still compares the exact HTML and all render-affecting values.

3. **Avoid screenshot geometry work when disabled.**
   - `PostCard` attaches `onGloballyPositioned` only while screenshot capture is
     enabled and clears stale bounds when disabled or disposed.

4. **Reduce repeated render work and gate media lifecycle.**
   - Remote HTML image loads now share an in-flight placeholder per URL within a
     `BbCodeView`, avoiding duplicate Coil requests when repeated HTML image tags
     resolve together. The existing drawable LRU cap remains unchanged.
   - `FilterEngine` caches plain text by post id and source message in a bounded
     256-entry LRU, so unchanged `post_text` conditions do not repeatedly strip
     BBCode; edits replace the cached value.
   - `EmbedHost` now forwards lifecycle pause/resume to its WebView while active;
     stop/destroy behavior on inactive screens remains in place.
   - TextView width repair now avoids repeated layout requests for an unchanged
     width; it schedules at most one repair per width while the mismatch persists.
   - Collapsed signatures render a cached plain-text preview instead of composing a
     full nested `BbCodeView`; expanding restores the rich renderer. Height
     measurement guards prevent the preview from being substituted before the
     initial rich-content measurement completes.

**Validation:** no build was run (per request). Check editor diagnostics, then
verify scrolling/re-entry, image gallery contents, edited posts, screenshot capture
on/off, nested quote/spoiler rendering, and WebView embed activation on device.

## Phase 4 — Image loading and caches (implemented)

1. **Reuse HTTP connections across image and API work.**
   - `AppGraph` owns one shared OkHttp connection pool/client factory. API calls,
     Coil image fetches, smilies, editor previews, and update checks reuse that pool;
     clients needing longer upload/download timeouts derive configured clients from
     the shared base rather than creating independent pools.

2. **Bound decode work to display requirements.**
   - `CachedAsyncImage` uses Coil's measured composable constraints, so avatars and
     small thumbnails do not decode at source resolution. Explicit avatar sizing is
     retained for the 22–80 dp call sites; data-URL sticker/image decoding keeps its
     bounded dimension/byte limits, and post/gallery images preserve their existing
     width-aware requests. Image HTTP streams remain capped at 64 MiB and API JSON
     reads at 16 MiB.
   - Data-saving attachment selection resolves the available thumbnail before the
     image request in `PostCard`, BBCode parsing, and `PostImageBlock`.

3. **Bound memory and maintenance cost.**
   - Enabled disk-cache reads are fronted by a bounded byte-weighted LRU; cache hits
     can avoid repeated file reads while entries remain resident. Writes update
     known size incrementally, and filesystem size scans/pruning are deferred and
     throttled off the fetch hot path. Disabling/clearing the cache evicts both disk
     and memory entries.
   - Smilie metadata registration is identity-guarded, and rich-content image
     requests remain deduplicated with bounded drawable/cache state.

**Validation:** no build or tests were run (per request). Editor diagnostics were
checked for touched files. Verify image dimensions, cache toggling/expiry/eviction,
repeated disk hits, data-saving attachment thumbnails, and concurrent requests on a
device before treating performance measurements as confirmed.

## Phase 5 — Network and API efficiency (implementation complete; device validation pending)

1. **Avoid duplicate catalog and unread work.**
   - `CatalogRepository` uses independent mutexes for nodes, smilies, and reactions.
     Concurrent requests for the same catalog share one load through the in-memory
     cache; unrelated catalog requests no longer block each other. Forced refreshes
     still fetch fresh data, and generation checks prevent pre-invalidation loads
     from repopulating an invalidated cache.
   - `AppState.refreshUnread` drops overlapping refresh attempts while either unread
     request is active. This keeps the existing separate endpoints and current count
     behavior while avoiding a second duplicate pair of network calls.

2. **Reuse thread page data already in RAM.**
   - `TuiVozApi.thread` and `threadPosts` return `PageRamCache` entries before making
     network calls unless explicitly forced. Cache keys include host, account, thread,
     and page; mutation paths retain targeted thread/post invalidation.
   - `PageRamCache.patchThread` mutates only the cached thread object fields rather
     than serializing and reparsing the entire JSON tree. Cached merged thread/post
     payloads are reused until either payload changes.

3. **Bound and streamline API responses.**
   - API response reading retains the existing 16 Mi-character cap and the current
     JSON/error response contract. JSON parsing still requires a response string
     because Android `org.json` has no streaming parser; the cap remains the safety
     boundary rather than introducing a second parser/dependency.

4. **Cancel stale API requests.**
   - `TuiVozApi.request` now uses OkHttp's asynchronous call API and binds coroutine
     cancellation to `Call.cancel()`. This cancels in-flight screen/API traffic when
     its calling coroutine is cancelled instead of blocking an IO thread until the
     response completes.
   - Smilie prefetch is already queue-bounded and runs on a dedicated executor;
     update checks/downloads preserve coroutine cancellation at their suspending
     boundary. These background operations are not screen-owned once queued, so they
     are intentionally not cancelled merely because a picker/screen closes.

**Validation:** no build or tests were run (per request). Editor diagnostics were
checked for changed Phase 5 files. Verify simultaneous catalog loads, unread refresh
bursts, thread cache invalidation/merge behavior, and cancellation of slow API calls
on device before treating performance measurements as confirmed.

## Phase 6 — WebView and editor (implementation complete; device validation pending)

1. **WebView lifecycle and cleanup.**
   - `BaseWebViewScreen` still destroys its WebView on disposal and now pauses it
     while its navigation entry is hidden or the host lifecycle is not resumed.
     Hidden WebViews stop in-flight loading and resume only when their screen is
     active again.
   - `IsolatedWebView` preserves its storage isolation and last-instance settings
     restoration. Removed global `WebViewDatabase` HTTP-auth cleanup from every
     last-embed teardown; per-embed destruction still stops loading, clears its
     view state/cache, and releases the storage lock.
   - Session profile preparation/capture remains tied to opening and page-finished
     events because cookie and localStorage persistence must remain correct across
     account and guest transitions.

2. **Visual editor input and bitmap bounds.**
   - `VisualEditor.emitVisual` compares serialized BBCode with its last emitted value
     before calling `onValueChange`, so duplicate text-watcher/content callbacks do
     not emit identical edits. `Editor.kt` also guards explicit editor operations,
     undo/redo, and visual-editor synchronization against duplicate callbacks while
     retaining the existing field-state snapshot and external-value synchronization.
   - Inline editor image downloads are capped at 16 MiB (including data URLs),
     decoded images remain limited to 1280 px on the longest side, and decoded
     images larger than 48 MiB are rejected by `ImageCodec`. The shared visual bitmap
     LRU still evicts when the last visual editor closes.
   - Visual `Spanned` content is rebuilt only when the BBCode, smilie catalog,
     attachments, image-proxy setting, or palette changes; selection-only and cursor
     updates retain the existing spans.

3. **Dialogs and pickers.**
   - Smilie prefetch now starts only after the lazy grid has visible items and is
     limited to the currently visible prefix; `SmilieCache` keeps its existing
     bounded queue. Sticker picker remains lazy, and sticker album-editor images
     remain in a keyed lazy grid. Album and image counts are already capped by
     `StickerRules` (`MAX_ALBUMS`/`MAX_IMAGES`), so replacing the remaining small
     action-button `FlowRow` is unnecessary.

**Validation:** no build or tests were run (per request). Editor diagnostics were
checked on touched files. Device validation remains needed for background/foreground
and nested-screen WebView behavior, embed teardown with multiple simultaneous
embeds, edit/undo/redo emission and history, large inline images, visible-only
smilie prefetch, and large sticker-album editing.

## Phase 7 — CI and regression workflow

- Keep the normal release workflows producing signed APKs; do not add a Baseline
  Profile workflow, profile producer module, or `profileinstaller`.
- The existing `android-debug.yml` push trigger currently runs only for changes
  under `TuiVozAndroid/app/**`; its `workflow_dispatch` remains available for
  manual runs. To make R8 coverage meaningful, include
  `TuiVozAndroid/app/proguard-rules.pro`, `TuiVozAndroid/app/build.gradle.kts`,
  and the shared Gradle files in the trigger paths (or rely on the manual
  dispatch for build-file/keep-rule changes), otherwise those changes do not
  produce a checked APK automatically.
- Add a lightweight performance/smoke check only if it runs reliably headless:
  build release, launch on emulator, exercise Home → Forum → Thread → Search →
  Settings, capture `am start -W` timing and `dumpsys meminfo`/`gfxinfo`, and fail
  only on hard errors (crash, ANR, missing screen).
- Store before/after measurements in the PR/workflow output so regressions are
  visible without comparing source code changes.
- Keep app UI free of test-only semantic tags unless a test requirement explicitly
  calls for them; performance work must not reintroduce them.

## Priority order

1. Startup cleanup deferral + root/selectors recomposition.
2. Keyed lazy list/grid rows in Home, Forum, Lists, Search, DM, Alerts, User,
   Sticker Manager, plus capped HeaderMenus previews.
3. Shared HTTP client and sized image requests (including `CachedAsyncImage`,
   `Avatar`, `TvImage`, and `ContentCache` memory/scan throttling).
4. Global BbCodeView parse/gallery cache and duplicate gallery parse removal.
5. PostTextView layout-repair guard and `onGloballyPositioned` screenshot-bound
   overhead.
6. WebView/editor lifecycle polish and singleton editor input emits.
7. CI measurement/smoke check, including build/keep-rule trigger paths.

## Definition of done

- Release app starts without legacy cleanup/filesystem scans on the normal path.
- No screen renders unbounded lists inside a single compose item, including
  header menus and sticker manager collections.
- Image requests declare display size and reuse shared HTTP connections; enabled
  disk-cache hits do not require a full-file memory allocation on every load.
- Repeated post scrolling does not reparse the same HTML or trigger layout repair
  loops.
- Data/cache/WebView memory stays bounded during stress journeys.
- Existing workflows build and publish optimized APKs with R8 full mode
  without Baseline Profile artifacts.
