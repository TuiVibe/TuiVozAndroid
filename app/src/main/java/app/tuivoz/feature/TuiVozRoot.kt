/** Compose root: OAuth handling, chrome, navigation stack, screen routing. */
package app.tuivoz.feature

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.core.AppGraph
import app.tuivoz.core.User
import app.tuivoz.settings.AppSettings
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.openUrl
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

@Composable
fun TuiVozRoot(graph: AppGraph, oauthUri: MutableState<Uri?>, deepLink: MutableState<Uri?>) {
    val tv = tvColors()
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsState()
    val session by graph.appState.session.collectAsState()
    var guestMode by remember { mutableStateOf(true) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginOverlay by remember { mutableStateOf(false) }
    var accountMenuOpen by remember { mutableStateOf(false) }
    var baseUrlConfigured by remember { mutableStateOf(graph.prefs.hasBaseUrl) }
    val entryIds = remember { AtomicLong(2L) }
    var stack by remember { mutableStateOf(listOf(NavEntry(1L, Screen.Home))) }
    val scope = rememberCoroutineScope()
    val stateHolder = rememberSaveableStateHolder()
    val push: (Screen) -> Unit = { stack = stack + NavEntry(entryIds.getAndIncrement(), it) }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }
    val replace: (Screen) -> Unit = { stack = stack.dropLast(1) + NavEntry(entryIds.getAndIncrement(), it) }
    val reset: (Screen) -> Unit = { stack = listOf(NavEntry(entryIds.getAndIncrement(), it)) }
    var previousEntryIds by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(stack) {
        val active = stack.mapTo(HashSet()) { it.id }
        (previousEntryIds - active).forEach { stateHolder.removeState(it) }
        previousEntryIds = active
    }

    LaunchedEffect(Unit) {
        graph.appState.refresh(silent = true)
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
                stack = listOf(NavEntry(1L, Screen.Home))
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
    val openSearchForum: (Long, String) -> Unit = { id, title -> push(Screen.SearchForum(id, title)) }
    val openSearchResults: (Long, String, String) -> Unit = { id, query, member -> push(Screen.SearchResults(id, query, member)) }
    val openProfilePost: (Long) -> Unit = { push(Screen.ProfilePostDetail(it)) }
    val openConversation: (Long) -> Unit = { push(Screen.ConversationDetail(it)) }

    fun requireLoginOrReset(screen: Screen) {
        if (session.loggedIn) reset(screen) else guestMode = false
    }

    fun openShortcut(url: String) {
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
                toast(context, e.message ?: "Không mở được phím tắt.")
            }
        }
    }

    val currentEntry = stack.last()
    val current = currentEntry.screen
    LaunchedEffect(deepLink.value, session.loaded, baseUrlConfigured) {
        val uri = deepLink.value ?: return@LaunchedEffect
        if (!baseUrlConfigured || !session.loaded) return@LaunchedEffect
        deepLink.value = null
        try {
            when (val target = resolveNavTarget(graph.api, uri.toString())) {
                is NavTarget.InApp -> reset(target.screen)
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
    LaunchedEffect(current, settings.vozSupport, session.loggedIn) {
        if (settings.vozSupport && session.loggedIn && graph.prefs.forumCookie.isNotBlank()) {
            try {
                graph.api.supportBeacon("d")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    Column(Modifier.fillMaxSize().background(tv.pageBg)) {
        Column(Modifier.fillMaxWidth().background(tv.headerBg).statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!settings.mergeShortcuts) {
                    Image(
                        painter = painterResource(R.drawable.voz_lockup),
                        contentDescription = "VOZ",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(51.dp)
                            .height(26.dp)
                            .clickable { reset(Screen.Home) }
                    )
                }
                if (settings.mergeShortcuts && settings.navShortcuts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        settings.navShortcuts.forEach { sc ->
                            Text(
                                sc.name,
                                color = tv.navFg,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { openShortcut(sc.url) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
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
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable { accountMenuOpen = true }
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
                                    reset(Screen.Bookmarks)
                                },
                                onWatched = {
                                    accountMenuOpen = false
                                    reset(Screen.Watched)
                                },
                                onSettings = {
                                    accountMenuOpen = false
                                    reset(Screen.Settings)
                                },
                                onSwitch = { acc ->
                                    accountMenuOpen = false
                                    scope.launch {
                                        try {
                                            graph.appState.switchAccount(acc.userId)
                                            stack = listOf(NavEntry(1L, Screen.Home))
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
                                            stack = listOf(NavEntry(1L, Screen.Home))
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
                                            stack = listOf(NavEntry(1L, Screen.Home))
                                            toast(context, "Đã đăng xuất")
                                        } else {
                                            toast(context, "Đã đăng xuất — chuyển sang tài khoản còn lại")
                                        }
                                    }
                                }
                            )
                        }
                        HeaderIcon(R.drawable.ic_mail, session.unreadConversations) { requireLoginOrReset(Screen.Dms) }
                        HeaderIcon(R.drawable.ic_bell, session.unreadAlerts) { requireLoginOrReset(Screen.Alerts) }
                        HeaderIcon(R.drawable.ic_search, 0) { reset(Screen.Search) }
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
                        HeaderIcon(R.drawable.ic_mail, session.unreadConversations) { requireLoginOrReset(Screen.Dms) }
                        HeaderIcon(R.drawable.ic_bell, session.unreadAlerts) { requireLoginOrReset(Screen.Alerts) }
                        HeaderIcon(R.drawable.ic_search, 0) { reset(Screen.Search) }
                    }
                }
            }
        }
        if (!settings.mergeShortcuts) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tv.navBg)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val inForum = current is Screen.Home || current is Screen.Forum || current is Screen.SearchForum ||
                    current is Screen.NewThreads || current is Screen.ThreadDetail || current is Screen.ComposeThread
                NavItem("Diễn đàn", inForum) { reset(Screen.Home) }
                NavItem("Bài mới", current is Screen.NewThreads) { reset(Screen.NewThreads) }
                NavItem("Tìm kiếm", current is Screen.Search || current is Screen.SearchResults) { reset(Screen.Search) }
                NavItem("Thông báo", current is Screen.Alerts, session.unreadAlerts) { requireLoginOrReset(Screen.Alerts) }
                NavItem("Hộp thư", current is Screen.Dms || current is Screen.ConversationDetail, session.unreadConversations) { requireLoginOrReset(Screen.Dms) }
                NavItem("Đánh dấu", current is Screen.Bookmarks) { requireLoginOrReset(Screen.Bookmarks) }
                NavItem("Theo dõi", current is Screen.Watched) { requireLoginOrReset(Screen.Watched) }
                NavItem("Cài đặt", current is Screen.Settings) { reset(Screen.Settings) }
                settings.navShortcuts.forEach { sc ->
                    NavItem(sc.name, false) { openShortcut(sc.url) }
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(tv.pageBg)
                .navigationBarsPadding()
                .imePadding()
        ) {
            val crumbAction: (() -> Unit)? = when (current) {
                is Screen.Forum -> ({ push(Screen.ComposeThread(current.nodeId, current.title)) })
                is Screen.SearchForum -> ({ push(Screen.ComposeThread(current.nodeId, current.title)) })
                else -> null
            }
            Breadcrumbs(
                items = breadcrumbsFor(current),
                merged = settings.mergeShortcuts,
                onHome = { reset(Screen.Home) },
                actionLabel = if (crumbAction != null) "Tạo chủ đề mới" else null,
                onAction = crumbAction
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                stateHolder.SaveableStateProvider(currentEntry.id) {
                when (val screen = current) {
                is Screen.Home -> HomeScreen(
                    onOpenForum = openForum,
                    onOpenSearchForum = openSearchForum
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
                is Screen.ThreadDetail -> ThreadScreen(
                    threadId = screen.threadId,
                    initialPage = screen.page,
                    focusPostId = screen.focusPostId,
                    initialUnread = screen.unread,
                    onBack = pop,
                    onOpenPage = { page -> push(Screen.ThreadDetail(screen.threadId, page)) },
                    onOpenUser = openUser,
                    onOpenConversation = openConversation,
                    onOpenForum = openForum
                )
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
                is Screen.Settings -> SettingsScreen(
                    onOpenForumLogin = { push(Screen.ForumLogin) },
                    onLoggedOut = {
                        guestMode = true
                        stack = listOf(NavEntry(1L, Screen.Home))
                    }
                )
                is Screen.ForumLogin -> ForumLoginScreen(onBack = pop)
            }
            }
            }
        }
    }
}

private fun breadcrumbsFor(screen: Screen): List<String> = when (screen) {
    is Screen.Home -> listOf("Diễn đàn")
    is Screen.Forum -> listOf("Diễn đàn", screen.title.ifBlank { "Diễn đàn" })
    is Screen.SearchForum -> listOf("Diễn đàn", screen.title.ifBlank { "Diễn đàn" })
    is Screen.NewThreads -> listOf("Diễn đàn", "Bài mới")
    is Screen.ThreadDetail -> listOf("Diễn đàn", "Chủ đề")
    is Screen.ComposeThread -> listOf("Diễn đàn", "Tạo chủ đề")
    is Screen.Search -> listOf("Diễn đàn", "Tìm kiếm")
    is Screen.SearchResults -> listOf("Diễn đàn", "Tìm kiếm")
    is Screen.Alerts -> listOf("Diễn đàn", "Thông báo")
    is Screen.Dms -> listOf("Diễn đàn", "Hộp thư")
    is Screen.ConversationDetail -> listOf("Diễn đàn", "Hộp thư")
    is Screen.Bookmarks -> listOf("Diễn đàn", "Đánh dấu")
    is Screen.Watched -> listOf("Diễn đàn", "Theo dõi")
    is Screen.UserProfile -> listOf("Diễn đàn", "Thành viên")
    is Screen.ProfilePostDetail -> listOf("Diễn đàn", "Bài viết")
    is Screen.Settings -> listOf("Diễn đàn", "Cài đặt")
    is Screen.ForumLogin -> listOf("Diễn đàn", "Đăng nhập forum")
}

@Composable
private fun Breadcrumbs(
    items: List<String>,
    merged: Boolean,
    onHome: () -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val tv = tvColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = if (merged) 0.dp else 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, label ->
                if (index > 0) {
                    Text(" › ", color = tv.chromeDimmed, fontSize = 14.sp, lineHeight = if (merged) 15.sp else 21.sp)
                }
                Text(
                    label,
                    color = tv.navFg,
                    fontSize = 14.sp,
                    lineHeight = if (merged) 15.sp else 21.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (index == 0 && items.size > 1) Modifier.clickable { onHome() } else Modifier
                )
            }
        }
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

@Composable
private fun NavItem(label: String, active: Boolean, badge: Int = 0, onClick: () -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(0.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp)
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                color = if (active) Color.White else tv.navFg,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (badge > 0) {
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier.background(tv.navActive, CircleShape).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (badge > 99) "99+" else badge.toString(), color = Color.White, fontSize = 10.sp)
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(3.dp)
                .background(if (active) tv.navActive else Color.Transparent)
        )
    }
}
