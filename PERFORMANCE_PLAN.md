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
  keep rules only.
- R8 full mode is the default in AGP 8.0+ and must remain enabled. Do not add
  `android.enableR8.fullMode=false` to `gradle.properties`.
- The app parses JSON manually with org.json and has no reflective serializer,
  so avoid broad `-keep` rules. Add only narrow rules for actual reflection/JNI
  needs.
- Inspect the release build's R8 analyzer/configuration output when changing
  dependencies or keep rules, and test the release APK's critical journeys:
  login/OAuth, Home/Forum/Thread, Search, deep links, image loading, embedded
  WebView, editor, settings/backup, and updates.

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

## Phase 1 — Startup and navigation shell

1. **Remove startup cleanup from the critical path: `core/AppGraph.kt`.**
   - `AppGraph` launches legacy storage/file cleanup on every process start.
   - Make cleanup idempotent and run it after initial UI/session load, or only when
     a legacy marker key exists. Avoid directory scans and recursive deletes on the
     normal launch path.
   - Configure page/content caches directly from the current settings value before
     launching the collection coroutine.

2. **Avoid unnecessary root recomposition: `feature/TuiVozRoot.kt`.**
   - The root collects the entire `AppSettings` and `SessionState`, so unrelated
     setting updates invalidate the whole navigation shell.
   - Keep only values needed by the shell at the root; move screen-specific settings
     consumption into screen or component selectors using `SettingsSelectors.kt`.
   - Do not animate chrome visibility while the initial screen is still loading if
     it causes extra root layouts; verify with layout/frame traces.

3. **Defer non-critical launch work: `feature/TuiVozRoot.kt` and `update/AppUpdater.kt`.**
   - Update checks already wait one frame; keep them off the startup frame and do not
     run network work while first screen content is loading.
   - Avoid launching support beacon work until a screen that needs it is actually
     visible and settled.

4. **Reduce first-run and login work.**
   - Keep `BaseUrlSetupScreen` limited to text input and normalization; do not trigger
     catalog/network loads until the host is saved.
   - Keep OAuth WebView creation lazy in `OAuthWebViewScreen`/`BaseWebViewScreen`.

## Phase 2 — Compose list and composition cost

1. **Stop building full lists inside a single Compose item.**
   - `feature/HomeScreen.kt`: `HomeScreen` puts all blocks in a `Column` inside
     `LazyColumn` items. Emit each block and each node row as separate lazy items,
     with stable keys and appropriate `contentType`.
   - `feature/ForumScreen.kt`: subforums, sticky threads, regular threads, and
     filter rows are rendered via `forEachIndexed` inside one `Column`. Convert
     rows to `item`/`items` entries with keys (`threadId`, `nodeId`) so only
     visible rows compose.
   - `feature/ForumScreen.kt` new threads: move each `ThreadRow` to a lazy item.
   - `feature/ListsScreens.kt`: bookmarks and watched lists render `rows`/`threads`
     with `forEachIndexed` inside one `Column`; split into lazy items and add keys.
   - `feature/SearchScreen.kt`: search results use one `Column` with
     `rows.forEachIndexed`; split rows into lazy items keyed by post/thread id.
   - `feature/DmScreen.kt`, `feature/AlertsScreen.kt`, `feature/UserScreen.kt`:
     apply the same pattern to message, alert, and wall-post rows where lists can
     grow beyond a screen.

2. **Stabilize item keys and avoid lambda churn.**
   - Use stable keys and a small set of `contentType` values for each list.
   - Move repeated per-row calculations (filter matching, date formatting, plain
     text extraction) outside `@Composable` bodies where possible or cache them in
     `remember(itemId, ...)`.
   - Avoid creating new closures/objects for every row when the same callback shape
     can be reused.

3. **Reduce settings-driven recomposition.**
   - Use the selectors in `settings/SettingsSelectors.kt` instead of collecting the
     whole settings object in list screens and row components.
   - Check components that call `TuiVozApp.graph.settings.settings.value` directly
     inside composition; pass values from selectors instead so a theme/font setting
     does not invalidate unrelated cards.

4. **Keep screen readiness and list restoration cheap.**
   - `rememberRestorableListState` runs a `snapshotFlow` for every list. Keep the
     flow active only while the list is actually composed/visible and prevent
     redundant restore calls on unrelated recompositions.

## Phase 3 — Thread and rich content rendering

1. **Cache parsed HTML blocks.**
   - `ui/components/BbCodeView.kt` calls `parseBlocks` repeatedly (top-level
     blocks, quote blocks, and spoiler blocks). Add a bounded/weak cache keyed by
     HTML + color/size-affecting inputs, or cache parsed blocks alongside the post
     model so scrolling back to a post does not re-run the parser.
   - `PostCard` already computes `preparePostHtml`; ensure `BbCodeView` does not
     recompute `preparePostHtml` or `parseBlocks` when the same post re-enters the
     viewport.

2. **Avoid duplicate gallery work.**
   - `PostCard` calls `galleryItemsFromHtml(preparedBodyHtml, ...)`, which reparses
     the same HTML that `BbCodeView` parses. Expose parsed blocks or gallery items
     from a shared cached result and disable duplicate parsing when
     `enableGallery = false`.

3. **Tame Android `TextView` layout churn.**
   - `BbCodeView.kt`'s `PostTextView` re-sets text and calls `requestLayout()` when
     a measured layout width disagrees with the current width. Keep the repair path
     for correctness, but make it a one-time repair and suppress redundant
     `onLayout`/`requestLayout` loops when the width is unchanged.
   - `HtmlTextView.update` constructs a new `renderKey` containing the full HTML on
     every composition. Compare stable hashes/versions or recompute only when the
     input/attachment hash actually changes.

4. **Reduce post/signature/image composition overhead.**
   - `PostCard` uses many `remember(...)` blocks and `TvImage` wrappers per post.
     Keep image URL resolution and size calculation memoized; avoid re-running
     format/date/plain-text work for unchanged post fields.
   - Signature content currently composes a nested `BbCodeView`; only compose the
     full signature when visible/expanded, or cache its prepared HTML/blocks.

5. **Make media embeds truly lazy.**
   - Verify `BbCodeView` creates `EmbedWebView` only after the user clicks
     "Bấm để tải embed" when `embedPlayback == "click"`; keep `active` false for
     offscreen/unfocused pages so WebViews are not created or resumed during scroll.
   - Ensure OEmbed/Douyin requests are canceled when the post leaves the screen
     (`LaunchedEffect` keys already include active; keep `active` wired).

## Phase 4 — Image loading and caches

1. **Use a single shared HTTP connection pool.**
   - `TuiVozApi`, `ContentCacheImageFetcher.Factory`, `EditorVisual`, `SmilieCache`,
     and `AppUpdater` each create their own `OkHttpClient`.
   - Expose a shared client factory in `core/` or `cache/` so API, images, smilies,
     and editor previews reuse connections/dispatcher/connection pool. Keep upload
     and long-download timeouts as client overrides only where needed.

2. **Add image request sizing and decode limits.**
   - `CachedAsyncImage` currently builds `ImageRequest(data).crossfade(true)` with no
     size. Use `AsyncImage` sizing/`size()` based on the composable's measured size
     (or explicit avatar/thumbnail dimensions) to avoid decoding full-resolution
     post images into small rows.
   - Check `TvImage` and avatar usage for explicit size hints; avatars should decode
     at `size` and post images at their display width.
   - Keep the existing 64 MB streaming cap and 16 MB API response cap.

3. **Avoid repeated disk reads and cache scans.**
   - `ContentCache.get` reads the whole file into memory on every hit; add an
     in-memory LRU for decoded/encoded entries and use `File.length()`/metadata
     before reading. Consider streaming reads for large images.
   - `ContentCache.pruneLocked` scans all files; throttle pruning or schedule it
     after writes/settings changes instead of on every entry when over budget.
   - `SmilieCache` and `AvatarStatic` already have LruCaches; ensure repeated
     `SmilieCache.register` on each `BbCodeView` composition is cheap (it uses weak
     references, but avoid repeated registration checks when the same list is
     already registered).

4. **Prefer data-saving thumbnails consistently.**
   - Confirm `dataSavingSafeImageSrc` is used in `PostCard`, `BbCodeView`, and
     `PostImageBlock` so data-saving mode does not fetch full attachment images
     before discovering the thumbnail.

## Phase 5 — Network and API efficiency

1. **Coalesce duplicate requests.**
   - `CatalogRepository` protects loads with a mutex and memory cache; verify it
     also coalesces concurrent calls for the same catalog and does not force refresh
     when cached data is valid.
   - `AppState.refreshUnread` makes two requests on every session refresh. Combine
     unread counts in one API/config request if the TuiVoz API supports it; otherwise
     schedule/cancel duplicate refresh calls and avoid refreshing while another
     refresh is in flight.

2. **Reuse thread page data already in RAM.**
   - `PageRamCache` already stores thread/posts payloads. Verify thread navigation
     and page swaps pop from memory before network, including after returning from
     WebView/deep links.
   - Avoid invalidating all pages on unrelated post reactions/bookmarks; keep
     targeted invalidation.

3. **Avoid unnecessary JSON parsing.**
   - `PageRamCache.getThread` rebuilds a new `JSONObject` when merging late posts.
     Cache the merged result until one side changes to avoid repeated copies during
     scroll/recomposition.
   - `TuiVozApi.request` parses every response as `JSONObject`; keep response caps
     and avoid reading the full body into a second string when already parsing.

4. **Cancel stale requests.**
   - Screen loads already use `LaunchedEffect` keys. Check coroutine cancellation
     paths around image downloads, `SmilieCache.prefetch`, and update checks so
     closing a screen/WebView stops pending work rather than completing and
     discarding it.

## Phase 6 — WebView and editor

1. **WebView lifecycle.**
   - `BaseWebViewScreen` destroys on dispose; keep this. Add `onPause`/`onResume`
     handling for offscreen/backgrounded WebViews so they stop loading when hidden.
   - `IsolatedWebView` is intentionally storage-free for post media. Ensure the last
     embed's teardown does not perform expensive WebView database cleanup on every
     post scroll; keep it only when the last embed closes.

2. **Visual editor input path.**
   - `EditorVisual` loads images through its own client and rebuilds `Spanned`
     content when `bbcode`, smilies, attachments, proxy, or palette change.
     Cache built visual spans by a content key and avoid rebuilding when only
     selection/cursor changes.
   - Keep `visualBitmapCache` eviction when the last editor closes; add a decoded
     size cap for large inline attachments to prevent scroll jank while typing.
   - `Editor.kt` runs two text-sync effects (`fieldState` snapshot and `value`
     effect). Ensure one source of truth prevents duplicate `onValueChange` and
     history updates while typing.

3. **Dialogs and pickers.**
   - `SmiliePickerDialog` and `StickerPickerDialog` use lazy grids. Keep prefetch
     bounded and do not start prefetch until the grid is actually visible; avoid
     loading every smilie when the dialog opens.
   - `StickerManagerScreen` lists albums/images in scrollable columns; switch
     large grids to lazy grids with keys.

## Phase 7 — CI and regression workflow

- Keep the normal release workflows producing signed APKs; do not add a Baseline
  Profile workflow, profile producer module, or `profileinstaller`.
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
2. Lazy list rows in Home, Forum, Lists, Search, DM, Alerts, User.
3. Shared HTTP client and sized image requests.
4. BbCodeView parse cache and duplicate gallery parse removal.
5. PostTextView layout-repair guard.
6. WebView/editor lifecycle polish.
7. CI measurement/smoke check.

## Definition of done

- Release app starts without legacy cleanup/filesystem scans on the normal path.
- No screen renders unbounded lists inside a single compose item.
- Image requests declare display size and reuse shared HTTP connections.
- Repeated post scrolling does not reparse the same HTML or trigger layout repair
  loops.
- Data/cache/WebView memory stays bounded during stress journeys.
- Existing workflows build and publish optimized APKs with R8 full mode
  without Baseline Profile artifacts.
