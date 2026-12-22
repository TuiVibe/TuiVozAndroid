/** Compose root: OAuth handling, chrome, navigation stack, screen routing. */
package app.tuivoz.feature

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.core.AppGraph
import app.tuivoz.core.User
import app.tuivoz.settings.AppSettings
import app.tuivoz.settings.NavShortcut
import app.tuivoz.settings.rememberResumeThreadEnabled
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.BreadcrumbItem
import app.tuivoz.ui.components.BreadcrumbTrail
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.LocalLinkHandler
import app.tuivoz.ui.components.LocalScreenActive
import app.tuivoz.ui.components.LocalTopChromeInset
import app.tuivoz.ui.components.openUrl
import app.tuivoz.ui.components.rememberDataSavingState
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

@Composable
fun TuiVozRoot(graph: AppGraph, oauthUri: MutableState<Uri?>, deepLink: MutableState<Uri?>) {
    val tv = tvColors()
    val context = LocalContext.current.applicationContext
    val settings by graph.settings.settings.collectAsState()
    val resumeEnabled = rememberResumeThreadEnabled()
    val session by graph.appState.session.collectAsState()
    val dataSaving = rememberDataSavingState()
    var dataSavingWasAuto by remember { mutableStateOf(false) }
    var guestMode by remember { mutableStateOf(true) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginOverlay by remember { mutableStateOf(false) }
    var accountMenuOpen by remember { mutableStateOf(false) }
    var dmMenuOpen by remember { mutableStateOf(false) }
    var alertsMenuOpen by remember { mutableStateOf(false) }
    var searchMenuOpen by remember { mutableStateOf(false) }
    var threadForums by remember { mutableStateOf<Map<Long, ForumCrumb>>(emptyMap()) }
    var baseUrlConfigured by remember { mutableStateOf(graph.prefs.hasBaseUrl) }
    val initialResume = remember {
        val s = graph.settings.settings.value
        val auto = s.resumeThreadMode == "on"
        val hint = s.resumeThreadMode == "off" && s.resumeThreadHint
        // launchResume returns null without reading disk when both resume options are off.
        graph.readingPosition.launchResume(auto = auto, hint = hint, baseUrl = graph.prefs.baseUrl)
    }
    val entryIds = remember { AtomicLong(if (initialResume?.auto == true) 3L else 2L) }
    var stack by remember {
        val autoResume = initialResume?.takeIf { it.auto }
        mutableStateOf(
            if (autoResume != null) {
                listOf(
                    NavEntry(1L, Screen.Home),
                    NavEntry(2L, Screen.ThreadDetail(
                        autoResume.position.threadId,
                        autoResume.position.page,
                        autoResume.position.postId,
                        resumeScrollOffset = autoResume.position.scrollOffset
                    ))
                )
            } else {
                listOf(NavEntry(1L, Screen.Home))
            }
        )
    }
    var shownEntry by remember { mutableStateOf(stack.last()) }
    var resumeHint by remember { mutableStateOf(initialResume?.takeIf { !it.auto }?.position) }
    var resumeTarget by remember {
        mutableStateOf(initialResume?.takeIf { it.auto }?.position)
    }
    var resumedThreadId by remember { mutableStateOf(initialResume?.takeIf { it.auto }?.position?.threadId ?: 0L) }

    var readyEntryId by remember { mutableStateOf(0L) }
    var readyGeneration by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val stateHolder = rememberSaveableStateHolder()
    val push: (Screen) -> Unit = { screen ->
        resumeHint = null
        stack = stack + NavEntry(entryIds.getAndIncrement(), screen)
    }
    val pop: () -> Unit = {
        if (stack.size > 1) {
            if (stack.last().screen is Screen.ThreadDetail) resumeTarget = null
            val next = stack.dropLast(1)
            stack = next
            shownEntry = next.last()
        }
    }
    val replace: (Screen) -> Unit = { screen ->
        resumeHint = null
        graph.readingPosition.clearAll()
        stack = stack.dropLast(1) + NavEntry(entryIds.getAndIncrement(), screen)
    }
    val reset: (Screen) -> Unit = { screen ->
        graph.readingPosition.clearAll()
        resumeHint = null
        stack = listOf(NavEntry(entryIds.getAndIncrement(), screen))
    }
    var previousEntryIds by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(stack, shownEntry.id) {
        val active = stack.mapTo(HashSet()) { it.id }
        active += shownEntry.id
        (previousEntryIds - active).forEach { stateHolder.removeState(it) }
        previousEntryIds = active
    }
    LaunchedEffect(Unit) {
        graph.appState.refresh(silent = true)
    }

    LaunchedEffect(resumeHint) {
        val hint = resumeHint ?: return@LaunchedEffect
        delay(3000)
        if (resumeHint == hint) resumeHint = null
    }

    LaunchedEffect(settings.resumeThreadMode, settings.resumeThreadHint) {
        if (settings.resumeThreadMode == "on" || !settings.resumeThreadHint) resumeHint = null
        graph.readingPosition.configure(
            auto = settings.resumeThreadMode == "on",
            hint = settings.resumeThreadMode == "off" && settings.resumeThreadHint
        )
    }

    LaunchedEffect(deepLink.value, session.loaded, baseUrlConfigured) {
        val uri = deepLink.value ?: return@LaunchedEffect
        if (!baseUrlConfigured || !session.loaded) return@LaunchedEffect
        deepLink.value = null
        resumeHint = null
        try {
            when (val target = resolveNavTarget(graph.api, uri.toString())) {
                is NavTarget.InApp -> push(target.screen)
                is NavTarget.External -> openUrl(context, target.url)
                is NavTarget.Login -> {
                    loginError = null
                    if (session.loggedIn) loginOverlay = true else guestMode = false
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(context, e.message ?: "Không mở được liên kết.")
        }
    }

    LaunchedEffect(baseUrlConfigured && session.loaded && readyEntryId != 0L) {
        if (baseUrlConfigured && session.loaded && readyEntryId != 0L) {
            graph.onInitialContentReady()
        }
    }

    LaunchedEffect(baseUrlConfigured, session.loaded, readyEntryId, readyGeneration) {
        if (!baseUrlConfigured || !session.loaded || readyEntryId == 0L) return@LaunchedEffect
        try {
            withFrameNanos { }
            graph.updater.checkOnLaunch()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(session.expired) {
        if (session.expired) {
            guestMode = false
            loginOverlay = false
            loginError = "Phiên đăng nhập đã hết hạn — cần đăng nhập lại."
        }
    }

    LaunchedEffect(oauthUri.value) {
        val uri = oauthUri.value ?: return@LaunchedEffect
        val oauthError = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        val state = uri.getQueryParameter("state")
        if (!oauthError.isNullOrBlank()) {
            loginError = oauthError
            guestMode = false
        } else if (!code.isNullOrBlank()) {
            val err = graph.auth.completeLogin(code, state.orEmpty())
            if (err == null) {
                loginError = null
                guestMode = false
                loginOverlay = false
                val home = NavEntry(1L, Screen.Home)
                graph.readingPosition.clearAll()
                stack = listOf(home)
                shownEntry = home
                toast(context, "Đăng nhập thành công.")
            } else {
                loginError = err
                guestMode = false
            }
        } else {
            loginError = "OAuth không trả về code."
            guestMode = false
        }
        oauthUri.value = null
    }

    if (!baseUrlConfigured) {
        BaseUrlSetupScreen(
            onSave = { normalized ->
                graph.prefs.baseUrl = normalized
                graph.api.clearPageCache()
                graph.catalogs.invalidate()
                baseUrlConfigured = true
            }
        )
        return
    }

    if (!session.loaded) {
        Box(
            Modifier.fillMaxSize().background(tv.pageBg).statusBarsPadding().navigationBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            LoadingBox()
        }
        return
    }

    if ((!session.loggedIn && !guestMode) || loginOverlay) {
        val addingAccount = loginOverlay && session.loggedIn
        val reauthAccountId = if (session.expired && !addingAccount) {
            graph.prefs.activeAccountId.takeIf { it > 0L }
        } else null
        LoginScreen(
            error = loginError ?: session.error?.takeUnless { it.contains("coroutine scope left the composition") },
            addingAccount = addingAccount,
            reauthAccountId = reauthAccountId,
            currentUsername = session.me?.username,
            onGuest = {
                loginOverlay = false
                if (!session.loggedIn) guestMode = true
                loginError = null
            },
            onOAuthUri = { oauthUri.value = it },
            onClearError = { loginError = null }
        )
        return
    }

    val openThread: (Long, Long?) -> Unit = { id, focus -> push(Screen.ThreadDetail(id, 1, focus)) }
    val openThreadPage: (Long, Int) -> Unit = { id, page -> push(Screen.ThreadDetail(id, page)) }
    val openThreadUnread: (Long) -> Unit = { id -> push(Screen.ThreadDetail(id, 1, null, unread = true)) }
    val openUser: (Long) -> Unit = { push(Screen.UserProfile(it)) }
    val openForum: (Long, String) -> Unit = { id, title -> push(Screen.Forum(id, title)) }
    val openForumCrumb: (Long, String) -> Unit = { id, title ->
        val previous = if (stack.size > 1) stack[stack.size - 2].screen else null
        if (previous is Screen.Forum && previous.nodeId == id) pop()
        else push(Screen.Forum(id, title))
    }
    val openSearchForum: (Long, String) -> Unit = { id, title -> push(Screen.SearchForum(id, title)) }
    val openSearchResults: (Long, String, String) -> Unit = { id, query, member -> push(Screen.SearchResults(id, query, member)) }
    val openProfilePost: (Long) -> Unit = { push(Screen.ProfilePostDetail(it)) }
    val openConversation: (Long) -> Unit = { push(Screen.ConversationDetail(it)) }

    fun requireLoginOrPush(screen: Screen) {
        if (session.loggedIn) push(screen) else guestMode = false
    }

    val linkHandler: (String) -> Unit = { url ->
        resumeHint = null
        scope.launch {
            try {
                when (val target = resolveNavTarget(graph.api, url)) {
                    is NavTarget.InApp -> {
                        val needsLogin = target.screen is Screen.Dms || target.screen is Screen.Alerts ||
                            target.screen is Screen.Bookmarks || target.screen is Screen.Watched
                        if (needsLogin && !session.loggedIn) {
                            guestMode = false
                        } else if (target.reset) {
                            reset(target.screen)
                        } else {
                            push(target.screen)
                        }
                    }
                    is NavTarget.External -> openUrl(context, target.url)
                    is NavTarget.Login -> {
                        loginError = null
                        if (session.loggedIn) loginOverlay = true else guestMode = false
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, e.message ?: "Không mở được liên kết.")
            }
        }
    }

    fun openShortcut(url: String) = linkHandler(url)

    val topEntry = stack.last()
    val currentEntry = shownEntry
    val current = currentEntry.screen
    LaunchedEffect(topEntry.id, readyEntryId) {
        if (readyEntryId == topEntry.id && shownEntry.id != topEntry.id) {
            shownEntry = topEntry
        }
    }
    LaunchedEffect(dataSaving, settings.dataSaving) {
        if (settings.dataSaving == "auto") {
            if (dataSaving && !dataSavingWasAuto) {
                toast(context, "Tiết kiệm dữ liệu: bật tự động theo thiết bị")
            }
            dataSavingWasAuto = dataSaving
        } else {
            dataSavingWasAuto = false
        }
    }

    LaunchedEffect(currentEntry.id, readyEntryId, settings.vozSupport, session.loggedIn) {
        if (readyEntryId == currentEntry.id && settings.vozSupport && session.loggedIn && graph.prefs.forumCookie.isNotBlank()) {
            try {
                graph.api.supportBeacon("d")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    val chromeHide = rememberChromeAutoHide(
        enabled = settings.autoHideChrome,
        resetKey = Triple(currentEntry.id, current::class, readyGeneration)
    )
    val chromeHidden = chromeHide.hidden
    LaunchedEffect(chromeHidden) {
        if (chromeHidden) {
            accountMenuOpen = false
            dmMenuOpen = false
            alertsMenuOpen = false
            searchMenuOpen = false
        }
    }
    val headerMenuIcons: @Composable () -> Unit = {
        val openLogin: () -> Unit = {
            dmMenuOpen = false
            alertsMenuOpen = false
            loginError = null
            if (session.loggedIn) loginOverlay = true else guestMode = false
        }
        Box {
            HeaderIcon(R.drawable.ic_mail, session.unreadConversations) {
                accountMenuOpen = false
                dmMenuOpen = true
                alertsMenuOpen = false
                searchMenuOpen = false
            }
            DmHeaderMenu(
                expanded = dmMenuOpen,
                onDismiss = { dmMenuOpen = false },
                loggedIn = session.loggedIn,
                onLogin = openLogin,
                onOpenConversation = openConversation,
                onOpenUser = openUser,
                onOpenAll = {
                    dmMenuOpen = false
                    requireLoginOrPush(Screen.Dms)
                },
                scope = scope
            )
        }
        Box {
            HeaderIcon(R.drawable.ic_bell, session.unreadAlerts) {
                accountMenuOpen = false
                alertsMenuOpen = true
                dmMenuOpen = false
                searchMenuOpen = false
            }
            AlertsHeaderMenu(
                expanded = alertsMenuOpen,
                onDismiss = { alertsMenuOpen = false },
                loggedIn = session.loggedIn,
                onLogin = openLogin,
                onOpenThread = openThread,
                onOpenProfilePost = openProfilePost,
                onOpenConversation = openConversation,
                onOpenUser = openUser,
                onOpenAll = {
                    alertsMenuOpen = false
                    requireLoginOrPush(Screen.Alerts)
                },
                scope = scope
            )
        }
        Box {
            HeaderIcon(R.drawable.ic_search, 0) {
                accountMenuOpen = false
                searchMenuOpen = true
                dmMenuOpen = false
                alertsMenuOpen = false
            }
            SearchHeaderMenu(
                expanded = searchMenuOpen,
                onDismiss = { searchMenuOpen = false },
                onOpenResults = openSearchResults,
                onOpenSearchPage = {
                    searchMenuOpen = false
                    push(Screen.Search)
                },
                onOpenAdvanced = {
                    searchMenuOpen = false
                    openUrl(context, graph.api.baseUrl.trimEnd('/') + "/forum/search/")
                },
                scope = scope
            )
        }
    }
    val accountActions: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (session.loggedIn && session.me != null) {
                val me = session.me!!
                val shown = displayUser(me, settings)
                Box {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                accountMenuOpen = true
                                dmMenuOpen = false
                                alertsMenuOpen = false
                                searchMenuOpen = false
                            }
                            .padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Avatar(user = shown, size = 24.dp)
                        Text(
                            shown.username,
                            color = Color.White,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 110.dp)
                        )
                    }
                    AccountMenu(
                        expanded = accountMenuOpen,
                        onDismiss = { accountMenuOpen = false },
                        shown = shown,
                        me = me,
                        accounts = session.accounts,
                        onProfile = {
                            accountMenuOpen = false
                            if (me.userId > 0) openUser(me.userId)
                        },
                        onBookmarks = {
                            accountMenuOpen = false
                            push(Screen.Bookmarks)
                        },
                        onWatched = {
                            accountMenuOpen = false
                            push(Screen.Watched)
                        },
                        onSettings = {
                            accountMenuOpen = false
                            push(Screen.Settings)
                        },
                        onSwitch = { acc ->
                            accountMenuOpen = false
                            scope.launch {
                                try {
                                    graph.appState.switchAccount(acc.userId)
                                    val home = NavEntry(1L, Screen.Home)
                                    graph.readingPosition.clearAll()
                                    stack = listOf(home)
                                    shownEntry = home
                                    toast(context, "Đã chuyển sang ${acc.username}")
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    toast(context, e.message ?: "Chuyển thất bại.")
                                }
                            }
                        },
                        onRemove = { acc ->
                            scope.launch {
                                graph.appState.logout(acc.userId)
                                if (!graph.appState.isLoggedIn) {
                                    guestMode = true
                                    loginOverlay = false
                                    val home = NavEntry(1L, Screen.Home)
                                    graph.readingPosition.clearAll()
                                    stack = listOf(home)
                                    shownEntry = home
                                }
                                toast(context, "Đã đăng xuất tài khoản đó")
                            }
                        },
                        onAdd = {
                            accountMenuOpen = false
                            loginError = null
                            loginOverlay = true
                        },
                        onLogout = {
                            accountMenuOpen = false
                            scope.launch {
                                graph.appState.logout(me.userId)
                                if (!graph.appState.isLoggedIn) {
                                    guestMode = true
                                    loginOverlay = false
                                    val home = NavEntry(1L, Screen.Home)
                                    graph.readingPosition.clearAll()
                                    stack = listOf(home)
                                    shownEntry = home
                                    toast(context, "Đã đăng xuất")
                                } else {
                                    toast(context, "Đã đăng xuất — chuyển sang tài khoản còn lại")
                                }
                            }
                        }
                    )
                }
                headerMenuIcons()
            } else {
                Text(
                    "Đăng nhập",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(tv.blockHeaderBg)
                        .clickable { guestMode = false }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
                headerMenuIcons()
            }
        }
    }

    val density = LocalDensity.current
    val mergeShortcuts = settings.mergeShortcuts
    val hasShortcuts = settings.navShortcuts.isNotEmpty()
    val crumbAction: (() -> Unit)? = when (current) {
        is Screen.Forum -> ({ push(Screen.ComposeThread(current.nodeId, current.title)) })
        is Screen.SearchForum -> ({ push(Screen.ComposeThread(current.nodeId, current.title)) })
        else -> null
    }
    val estimatedChromeHeight = with(density) {
        val headerRows = if (mergeShortcuts) 44.dp else 44.dp + if (hasShortcuts) 44.dp else 0.dp
        val topPad = if (mergeShortcuts) 0.dp else 14.dp
        val textHeight = (if (mergeShortcuts) 15.sp else 21.sp).toDp()
        val actionHeight = if (crumbAction != null) {
            12.dp + maxOf(15.dp, 12.sp.toDp() * 1.35f)
        } else 0.dp
        headerRows + topPad + maxOf(textHeight, actionHeight) + 10.dp
    }
    var measuredChromeHeight by remember { mutableStateOf<Dp?>(null) }
    val chromeHeight = measuredChromeHeight ?: estimatedChromeHeight
    val statusBarBand by animateColorAsState(
        targetValue = if (chromeHidden) tv.pageBg else tv.headerBg,
        animationSpec = tween(200),
        label = "chromeStatusBand"
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(statusBarBand)
            .statusBarsPadding()
    ) {
        CompositionLocalProvider(LocalTopChromeInset provides chromeHeight) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tv.pageBg)
                    .imePadding()
                    .nestedScroll(chromeHide.connection)
            ) {
                val visibleEntries = buildList {
                    if (topEntry.id != shownEntry.id) add(topEntry)
                    add(shownEntry)
                }
                val pendingSwap = topEntry.id != shownEntry.id
                visibleEntries.forEach { entry ->
                    val hidden = entry.id != shownEntry.id
                    key(entry.id) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(
                                    if (hidden) {
                                        Modifier.pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                                }
                                            }
                                        }
                                    } else Modifier
                                )
                                .alpha(if (hidden) 0f else 1f)
                        ) {
                            stateHolder.SaveableStateProvider(entry.id) {
                                val markReady = remember(entry.id) {
                                    {
                                        readyEntryId = entry.id
                                        readyGeneration++
                                        Unit
                                    }
                                }
                                CompositionLocalProvider(
                                    LocalScreenReady provides markReady,
                                    LocalLinkHandler provides linkHandler,
                                    LocalScreenActive provides (!hidden && !pendingSwap)
                                ) {
                                    when (val screen = entry.screen) {
                                        is Screen.Home -> HomeScreen(
                                            onOpenForum = openForum,
                                            onOpenSearchForum = openSearchForum,
                                            onOpenThread = openThreadUnread
                                        )
                                        is Screen.Forum -> ForumScreen(
                                            nodeId = screen.nodeId,
                                            isSearchForum = false,
                                            onOpenThread = openThreadPage,
                                            onOpenUnread = openThreadUnread,
                                            onOpenUser = openUser,
                                            onOpenConversation = openConversation,
                                            onOpenForum = openForum,
                                            onOpenSearchForum = openSearchForum
                                        )
                                        is Screen.SearchForum -> ForumScreen(
                                            nodeId = screen.nodeId,
                                            isSearchForum = true,
                                            onOpenThread = openThreadPage,
                                            onOpenUnread = openThreadUnread,
                                            onOpenUser = openUser,
                                            onOpenConversation = openConversation,
                                            onOpenForum = openForum,
                                            onOpenSearchForum = openSearchForum
                                        )
                                        is Screen.NewThreads -> NewThreadsScreen(
                                            onOpenThread = openThreadPage,
                                            onOpenUnread = openThreadUnread,
                                            onOpenUser = openUser,
                                            onOpenConversation = openConversation
                                        )
                                        is Screen.ThreadDetail -> {
                                            val target = if (resumeEnabled) {
                                                resumeTarget
                                                    ?: graph.readingPosition.current?.takeIf { it.threadId == screen.threadId }
                                            } else null
                                            ThreadScreen(
                                                threadId = screen.threadId,
                                                initialPage = screen.page,
                                                focusPostId = screen.focusPostId,
                                                initialUnread = screen.unread,
                                                resumePostId = target
                                                    ?.takeIf { it.page == screen.page }?.postId
                                                    ?: (if (resumeEnabled) screen.resumePostId.takeIf { it > 0L } else null) ?: 0L,
                                                resumeScrollOffset = target
                                                    ?.takeIf { it.page == screen.page }?.scrollOffset
                                                    ?: (if (resumeEnabled) screen.resumeScrollOffset else 0),
                                                onBack = pop,
                                                onReadingPosition = { page, postId, scrollOffset ->
                                                    if (resumeEnabled) {
                                                        graph.readingPosition.update(screen.threadId, page, postId, scrollOffset)
                                                    }
                                                    if (resumedThreadId == screen.threadId) resumedThreadId = 0L
                                                },
                                                onOpenPage = { page ->
                                                    resumeTarget = null
                                                    push(Screen.ThreadDetail(screen.threadId, page))
                                                },
                                                onOpenUser = openUser,
                                                onOpenConversation = openConversation,
                                                onOpenForum = openForumCrumb,
                                                onOpenHome = { reset(Screen.Home) },
                                                onForumInfo = { nodeId, title ->
                                                    if (nodeId > 0L && title.isNotBlank()) {
                                                        val crumb = ForumCrumb(nodeId, title)
                                                        if (threadForums[screen.threadId] != crumb) {
                                                            val next = LinkedHashMap(threadForums)
                                                            next[screen.threadId] = crumb
                                                            while (next.size > 100) next.remove(next.keys.first())
                                                            threadForums = next
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        is Screen.ComposeThread -> ComposeThreadScreen(
                                            nodeId = screen.nodeId,
                                            nodeTitle = screen.nodeTitle,
                                            onCreated = { id -> replace(Screen.ThreadDetail(id)) },
                                            onBack = pop
                                        )
                                        is Screen.Search -> SearchScreen(onResults = openSearchResults)
                                        is Screen.SearchResults -> SearchResultsScreen(
                                            searchId = screen.searchId,
                                            query = screen.query,
                                            member = screen.member,
                                            onOpenThread = { threadId, postId -> openThread(threadId, postId) },
                                            onOpenUser = openUser
                                        )
                                        is Screen.Alerts -> AlertsScreen(
                                            onOpenThread = openThread,
                                            onOpenProfilePost = openProfilePost,
                                            onOpenConversation = openConversation,
                                            onOpenUser = openUser
                                        )
                                        is Screen.Dms -> DmListScreen(
                                            onOpenConversation = openConversation,
                                            onOpenUser = openUser
                                        )
                                        is Screen.ConversationDetail -> ConversationScreen(
                                            conversationId = screen.conversationId,
                                            onBack = pop,
                                            onOpenUser = openUser
                                        )
                                        is Screen.Bookmarks -> BookmarksScreen(
                                            onOpenThread = { threadId, postId -> openThread(threadId, postId) },
                                            onOpenUser = openUser
                                        )
                                        is Screen.Watched -> WatchedScreen(
                                            onOpenThread = openThreadPage,
                                            onOpenUnread = openThreadUnread,
                                            onOpenUser = openUser,
                                            onOpenConversation = openConversation
                                        )
                                        is Screen.UserProfile -> UserProfileScreen(
                                            userId = screen.userId,
                                            onOpenUser = openUser,
                                            onOpenProfilePost = openProfilePost,
                                            onOpenSearchResults = openSearchResults,
                                            onOpenConversation = openConversation
                                        )
                                        is Screen.ProfilePostDetail -> ProfilePostDetailScreen(
                                            profilePostId = screen.profilePostId,
                                            onOpenUser = openUser
                                        )
                                        is Screen.Settings -> SettingsScreen()
                                        is Screen.ForumLogin -> ForumLoginScreen(onBack = pop)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .clipToBounds()
        ) {
            AnimatedVisibility(
                visible = !chromeHidden,
                enter = slideInVertically(
                    animationSpec = tween(200),
                    initialOffsetY = { -it }
                ) + fadeIn(animationSpec = tween(200)),
                exit = slideOutVertically(
                    animationSpec = tween(180),
                    targetOffsetY = { -it }
                ) + fadeOut(animationSpec = tween(140))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.pageBg)
                        .then(
                            if (chromeHidden) {
                                // Swallow taps on the bar while it slides out so they don't hit the content.
                                Modifier.pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                        }
                                    }
                                }
                            } else Modifier
                        )
                        .onSizeChanged { size ->
                            if (size.height > 0) {
                                val dp = with(density) { size.height.toDp() }
                                if (dp != measuredChromeHeight) measuredChromeHeight = dp
                            }
                        }
                ) {
                    if (mergeShortcuts) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tv.headerBg)
                                .height(44.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (hasShortcuts) {
                                HeaderShortcuts(
                                    shortcuts = settings.navShortcuts,
                                    onOpen = { openShortcut(it) },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            accountActions()
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tv.headerBg)
                                .height(44.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(R.drawable.voz_lockup),
                                contentDescription = "VOZ",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .width(51.dp)
                                    .height(26.dp)
                                    .clickable { reset(Screen.Home) }
                            )
                            Spacer(Modifier.weight(1f))
                            accountActions()
                        }
                        if (hasShortcuts) {
                            HeaderShortcuts(
                                shortcuts = settings.navShortcuts,
                                onOpen = { openShortcut(it) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(tv.headerBg)
                                    .height(44.dp)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Breadcrumbs(
                        items = breadcrumbsFor(
                            screen = current,
                            threadForums = threadForums,
                            onHome = { reset(Screen.Home) },
                            onOpenForum = openForumCrumb
                        ),
                        merged = mergeShortcuts,
                        actionLabel = if (crumbAction != null) "Tạo chủ đề mới" else null,
                        onAction = crumbAction
                    )
                }
            }
        }
        UpdateBadgeOverlay(graph = graph, topPadding = 8.dp)
        resumeHint?.let { hint ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 60.dp)
                    .wrapContentWidth()
                    .widthIn(max = 320.dp)
                    .shadow(6.dp, RoundedCornerShape(10.dp), clip = false)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tv.surface)
                    .border(1.dp, tv.link.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .clickable {
                        resumeHint = null
                        resumeTarget = hint
                        push(Screen.ThreadDetail(
                            hint.threadId,
                            hint.page,
                            hint.postId,
                            resumeScrollOffset = hint.scrollOffset
                        ))
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Xem tiếp thread đã xem",
                        color = tv.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "✕",
                        color = tv.dimmed,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { resumeHint = null }
                            .padding(4.dp)
                    )
                }
            }
        }
    }
}

private data class ForumCrumb(val nodeId: Long, val title: String)

private fun breadcrumbsFor(
    screen: Screen,
    threadForums: Map<Long, ForumCrumb>,
    onHome: () -> Unit,
    onOpenForum: (Long, String) -> Unit
): List<BreadcrumbItem> {
    val home = BreadcrumbItem("Diễn đàn", onHome)
    fun trail(second: String, onSecond: (() -> Unit)? = null): List<BreadcrumbItem> =
        listOf(home, BreadcrumbItem(second, onSecond))

    return when (screen) {
        is Screen.Home -> listOf(BreadcrumbItem("Diễn đàn"))
        is Screen.Forum -> trail(screen.title.ifBlank { "Diễn đàn" })
        is Screen.SearchForum -> trail(screen.title.ifBlank { "Diễn đàn" })
        is Screen.NewThreads -> trail("Bài mới")
        is Screen.ThreadDetail -> {
            val forum = threadForums[screen.threadId]
            if (forum != null && forum.title.isNotBlank()) {
                trail(forum.title, { onOpenForum(forum.nodeId, forum.title) })
            } else {
                listOf(home)
            }
        }
        is Screen.ComposeThread -> trail("Tạo chủ đề")
        is Screen.Search -> trail("Tìm kiếm")
        is Screen.SearchResults -> trail("Tìm kiếm")
        is Screen.Alerts -> trail("Thông báo")
        is Screen.Dms -> trail("Hộp thư")
        is Screen.ConversationDetail -> trail("Hộp thư")
        is Screen.Bookmarks -> trail("Đánh dấu")
        is Screen.Watched -> trail("Theo dõi")
        is Screen.UserProfile -> trail("Thành viên")
        is Screen.ProfilePostDetail -> trail("Bài viết")
        is Screen.Settings -> trail("Cài đặt")
        is Screen.ForumLogin -> trail("Đăng nhập forum")
    }
}

@Composable
private fun Breadcrumbs(
    items: List<BreadcrumbItem>,
    merged: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = if (merged) 0.dp else 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BreadcrumbTrail(
            items = items,
            merged = merged,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFC24D15))
                    .border(1.dp, Color(0xFFA84312), RoundedCornerShape(4.dp))
                    .clickable { onAction() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
                Text(actionLabel, color = Color.White, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

private fun displayUser(me: User, settings: AppSettings): User = when (settings.anonMode) {
    "hide" -> User(0, "User", emptyMap(), "", 0, 0, 0, false, true, false, "")
    "mimic" -> settings.anonMimic?.let { m ->
        User(m.userId, m.username, m.avatarUrls, "", 0, 0, 0, false, true, false, "")
    } ?: me
    else -> me
}

@Composable
private fun AccountMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    shown: User,
    me: User,
    accounts: List<User>,
    onProfile: () -> Unit,
    onBookmarks: () -> Unit,
    onWatched: () -> Unit,
    onSettings: () -> Unit,
    onSwitch: (User) -> Unit,
    onRemove: (User) -> Unit,
    onAdd: () -> Unit,
    onLogout: () -> Unit
) {
    val tv = tvColors()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(240.dp)
            .background(tv.contentBg)
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(tv.quoteBorder))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(tv.contentBgAlt)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                shown.username,
                color = tv.link,
                fontSize = 16.sp,
                lineHeight = 24.sp
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
        AccountMenuLink("Hồ sơ", onProfile)
        AccountMenuLink("Đánh dấu", onBookmarks)
        AccountMenuLink("Theo dõi", onWatched)
        AccountMenuLink("Cài đặt", onSettings)
        if (accounts.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
            Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                Text(
                    "CHUYỂN TÀI KHOẢN",
                    color = tv.dimmed.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    lineHeight = 16.5f.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.44.sp,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp)
                )
                accounts.forEach { acc ->
                    val active = acc.userId == me.userId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !active) { onSwitch(acc) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Avatar(user = acc, size = 26.dp)
                        Text(
                            acc.username.ifBlank { "#${acc.userId}" },
                            color = tv.text,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (active) {
                            Text(
                                "✓",
                                color = tv.link,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .clickable { onRemove(acc) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "×",
                                    color = tv.text.copy(alpha = 0.55f),
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }
                Text(
                    "+ Thêm tài khoản",
                    color = tv.link,
                    fontSize = 13.sp,
                    lineHeight = 19.5f.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAdd() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onLogout() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_logout),
                contentDescription = null,
                tint = tv.link,
                modifier = Modifier.size(16.dp)
            )
            Text("Đăng xuất", color = tv.link, fontSize = 14.sp, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun AccountMenuLink(label: String, onClick: () -> Unit) {
    val tv = tvColors()
    Text(
        label,
        color = tv.link,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    )
}

@Composable
private fun HeaderShortcuts(
    shortcuts: List<NavShortcut>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        shortcuts.forEach { sc ->
            Text(
                sc.name,
                color = tv.navFg,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onOpen(sc.url) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HeaderIcon(iconRes: Int, badge: Int, onClick: () -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(4.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tv.headerFg,
            modifier = Modifier.size(17.dp)
        )
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .background(Color(0xFFE02E2E), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (badge > 99) "99+" else badge.toString(),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
