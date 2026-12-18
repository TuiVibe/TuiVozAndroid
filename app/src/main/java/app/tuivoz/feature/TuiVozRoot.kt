/** Compose root: OAuth handling, chrome, navigation stack, screen routing. */
package app.tuivoz.feature

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.AppGraph
import app.tuivoz.core.User
import app.tuivoz.settings.AppSettings
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.openUrl
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors

@Composable
fun TuiVozRoot(graph: AppGraph, oauthUri: MutableState<Uri?>) {
    val tv = tvColors()
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsState()
    val session by graph.appState.session.collectAsState()
    var guestMode by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var baseUrlConfigured by remember { mutableStateOf(graph.prefs.hasBaseUrl) }
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Home)) }

    LaunchedEffect(Unit) {
        graph.appState.refresh(silent = true)
    }

    LaunchedEffect(oauthUri.value) {
        val uri = oauthUri.value ?: return@LaunchedEffect
        oauthUri.value = null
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
                stack = listOf(Screen.Home)
                toast(context, "Đăng nhập thành công.")
            } else {
                loginError = err
                guestMode = false
            }
        } else {
            loginError = "OAuth không trả về code."
            guestMode = false
        }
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
        Box(Modifier.fillMaxSize().background(tv.pageBg), contentAlignment = Alignment.Center) {
            LoadingBox()
        }
        return
    }

    if (!session.loggedIn && !guestMode) {
        LoginScreen(
            error = loginError ?: session.error,
            onGuest = { guestMode = true }
        )
        return
    }

    val push: (Screen) -> Unit = { stack = stack + it }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }
    val replace: (Screen) -> Unit = { stack = stack.dropLast(1) + it }
    val reset: (Screen) -> Unit = { stack = listOf(it) }
    val openThread: (Long, Long?) -> Unit = { id, focus -> push(Screen.ThreadDetail(id, 1, focus)) }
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
        val clean = url.trim()
        val id = Regex("(\\d+)/?$").find(clean.trimEnd('/'))?.groupValues?.get(1)?.toLongOrNull()
        when {
            clean.startsWith("/s/") && id != null -> openSearchForum(id, "")
            clean.startsWith("/f/") && id != null -> openForum(id, "")
            clean.startsWith("/t/") && id != null -> openThread(id, null)
            clean == "/new" || clean.startsWith("/new?") -> reset(Screen.NewThreads)
            clean.startsWith("/search") -> reset(Screen.Search)
            clean.startsWith("/direct-messages") -> requireLoginOrReset(Screen.Dms)
            clean.startsWith("/alerts") -> requireLoginOrReset(Screen.Alerts)
            clean.startsWith("/bookmarks") -> requireLoginOrReset(Screen.Bookmarks)
            clean.startsWith("/watched") -> requireLoginOrReset(Screen.Watched)
            clean.startsWith("/cai-dat") -> reset(Screen.Settings)
            clean.startsWith("http://") || clean.startsWith("https://") -> openUrl(context, clean)
            else -> openUrl(context, graph.api.baseUrl + clean)
        }
    }

    val current = stack.last()
    BackHandler(enabled = stack.size > 1) { pop() }

    Column(Modifier.fillMaxSize().background(tv.pageBg)) {
        Column(Modifier.fillMaxWidth().background(tv.headerBg)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.clickable { reset(Screen.Home) }.padding(end = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("VOZ", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Box(Modifier.width(30.dp).height(2.dp).background(tv.navActive))
                }
                if (settings.mergeShortcuts && settings.navShortcuts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        settings.navShortcuts.forEach { sc ->
                            Text(
                                sc.name,
                                color = tv.headerFg,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { openShortcut(sc.url) }.padding(horizontal = 6.dp, vertical = 5.dp),
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (session.loggedIn && session.me != null) {
                    val shown = displayUser(session.me!!, settings)
                    if (settings.anonMode != "hide") {
                        Avatar(
                            user = shown,
                            size = 24.dp,
                            onClick = if (shown.userId > 0) ({ openUser(shown.userId) }) else null
                        )
                        Text(
                            shown.username,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .clickable(enabled = shown.userId > 0) { openUser(shown.userId) }
                        )
                    }
                    HeaderIcon("🔔", session.unreadAlerts) { requireLoginOrReset(Screen.Alerts) }
                    HeaderIcon("✉", session.unreadConversations) { requireLoginOrReset(Screen.Dms) }
                    HeaderIcon("⚙", 0) { reset(Screen.Settings) }
                } else {
                    Text(
                        "Đăng nhập",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { guestMode = false }.padding(6.dp)
                    )
                }
            }
            if (!settings.mergeShortcuts && settings.navShortcuts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.headerBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    settings.navShortcuts.forEach { sc ->
                        Text(
                            sc.name,
                            color = tv.headerFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { openShortcut(sc.url) }.padding(horizontal = 6.dp, vertical = 4.dp),
                            maxLines = 1
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tv.navBg)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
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
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(tv.pageBg).padding(6.dp)) {
            when (val screen = current) {
                is Screen.Home -> HomeScreen(
                    onOpenForum = openForum,
                    onOpenSearchForum = openSearchForum
                )
                is Screen.Forum -> ForumScreen(
                    nodeId = screen.nodeId,
                    isSearchForum = false,
                    onOpenThread = { openThread(it, null) },
                    onOpenUser = openUser,
                    onCreateThread = { id, title -> push(Screen.ComposeThread(id, title)) },
                    onOpenForum = openForum,
                    onOpenSearchForum = openSearchForum
                )
                is Screen.SearchForum -> ForumScreen(
                    nodeId = screen.nodeId,
                    isSearchForum = true,
                    onOpenThread = { openThread(it, null) },
                    onOpenUser = openUser,
                    onCreateThread = { id, title -> push(Screen.ComposeThread(id, title)) },
                    onOpenForum = openForum,
                    onOpenSearchForum = openSearchForum
                )
                is Screen.NewThreads -> NewThreadsScreen(
                    onOpenThread = { openThread(it, null) },
                    onOpenUser = openUser
                )
                is Screen.ThreadDetail -> ThreadScreen(
                    threadId = screen.threadId,
                    initialPage = screen.page,
                    focusPostId = screen.focusPostId,
                    onBack = pop,
                    onOpenUser = openUser,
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
                    onOpenThread = { openThread(it, null) },
                    onOpenUser = openUser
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
                    onOpenStickerManager = { push(Screen.StickerManager) },
                    onLoggedOut = {
                        guestMode = false
                        stack = listOf(Screen.Home)
                    }
                )
                is Screen.ForumLogin -> ForumLoginScreen(onBack = pop)
                is Screen.StickerManager -> StickerManagerScreen()
            }
        }
    }
}

private fun displayUser(me: User, settings: AppSettings): User = when (settings.anonMode) {
    "mimic" -> settings.anonMimic?.let { m ->
        User(m.userId, m.username, m.avatarUrls, "", 0, 0, 0, false, true, false, "")
    } ?: me
    else -> me
}

@Composable
private fun HeaderIcon(symbol: String, badge: Int, onClick: () -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 5.dp, vertical = 4.dp)
    ) {
        Text(symbol, color = tv.headerFg, fontSize = 17.sp)
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .background(tv.navActive, CircleShape)
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (badge > 99) "99+" else badge.toString(), color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun NavItem(label: String, active: Boolean, badge: Int = 0, onClick: () -> Unit) {
    val tv = tvColors()
    Column(
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                color = if (active) Color.White else tv.navFg,
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1
            )
            if (badge > 0) {
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier.background(tv.navActive, CircleShape).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (badge > 99) "99+" else badge.toString(), color = Color.White, fontSize = 9.sp)
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(24.dp).height(2.dp).background(if (active) tv.navActive else Color.Transparent))
    }
}
