/** Thread detail, posts, reactions, moderation, quick reply. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Fmt
import app.tuivoz.core.Pagination
import app.tuivoz.core.Post
import app.tuivoz.core.Reaction
import app.tuivoz.core.ReactionUser
import app.tuivoz.core.ReactorStrip
import app.tuivoz.core.Thread
import app.tuivoz.core.int
import app.tuivoz.core.long
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.data.resolveUnreadTarget
import app.tuivoz.filters.FilterEngine
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.settings.rememberAnonHideReply
import app.tuivoz.settings.rememberFullNumbers
import app.tuivoz.settings.rememberInfiniteScroll
import app.tuivoz.settings.rememberReactorNames
import app.tuivoz.settings.rememberResumeThreadEnabled
import app.tuivoz.ui.components.screenContentPadding
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.BreadcrumbItem
import app.tuivoz.ui.components.BreadcrumbTrail
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.FilteredContent
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.LocalScreenActive
import app.tuivoz.ui.components.PaginationBar
import app.tuivoz.ui.components.PostCard
import app.tuivoz.ui.components.RichEditor
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun ThreadScreen(
    threadId: Long,
    initialPage: Int = 1,
    focusPostId: Long? = null,
    initialUnread: Boolean = false,
    resumeScrollOffset: Int = 0,
    onBack: () -> Unit,
    onOpenPage: (Int) -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit = {},
    onOpenForum: (Long, String) -> Unit,
    onOpenHome: () -> Unit = {},
    onForumInfo: (Long, String) -> Unit = { _, _ -> },
    onReadingPosition: (Int, Long, Int) -> Unit = { _, _, _ -> },
    resumePostId: Long = 0L
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val isPhone = LocalConfiguration.current.screenWidthDp <= 620
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    val session by graph.appState.session.collectAsState()
    val filters by graph.filters.filters.collectAsState()
    val fullNumbers = rememberFullNumbers()
    val infiniteScroll = rememberInfiniteScroll()
    val reactorNames = rememberReactorNames()
    val anonHideReply = rememberAnonHideReply()
    val resumeEnabled = rememberResumeThreadEnabled()
    val screenActive = LocalScreenActive.current

    var thread by remember { mutableStateOf<Thread?>(null) }
    var posts by remember { mutableStateOf<List<Post>>(emptyList()) }
    val postAttachments = remember(posts) {
        posts.flatMap { it.attachments }.associateBy({ it.attachmentId }, { it })
    }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var topPagination by remember { mutableStateOf(Pagination(initialPage, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(initialPage) }
    var pageRequest by rememberSaveable { mutableIntStateOf(initialPage) }
    var postPages by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var scrollArmed by remember { mutableStateOf(infiniteScroll == "on") }
    var userGestured by remember { mutableStateOf(false) }
    var reactions by remember { mutableStateOf<List<Reaction>>(emptyList()) }
    var unreadResolved by rememberSaveable { mutableStateOf(!initialUnread) }
    var localFocusId by rememberSaveable { mutableStateOf(0L) }
    val effectiveFocus = localFocusId.takeIf { it > 0L } ?: focusPostId

    // Restore target of this viewer: focus post (explicit) or last read post (resume). Set once when
    // the list is ready, then only moved by user scrolling; never saved across launches.
    var restorePostId by remember(threadId, initialPage, focusPostId) { mutableStateOf(0L) }
    var restoreOffset by remember(threadId, initialPage, focusPostId) { mutableStateOf(0) }
    var restored by remember(threadId, initialPage, focusPostId) { mutableStateOf(false) }

    var replyText by remember { mutableStateOf("") }
    var replyAttachmentKey by remember { mutableStateOf<String?>(null) }
    var replyFocusRequest by remember { mutableIntStateOf(0) }
    var replyFocused by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var editingPost by remember { mutableStateOf<Post?>(null) }
    var editText by remember { mutableStateOf("") }
    var editAttachmentKey by remember { mutableStateOf<String?>(null) }
    var reportPost by remember { mutableStateOf<Post?>(null) }
    var deletePost by remember { mutableStateOf<Post?>(null) }
    var warnPost by remember { mutableStateOf<Post?>(null) }
    var warnings by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var reactorPost by remember { mutableStateOf<Post?>(null) }
    var reactorUsers by remember { mutableStateOf<List<ReactionUser>>(emptyList()) }
    var reactorLoading by remember { mutableStateOf(false) }
    var reactorStrips by remember { mutableStateOf<Map<Long, ReactorStrip>>(emptyMap()) }
    var bookmarkPending by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showThreadMenu by remember { mutableStateOf(false) }
    var showEditThread by remember { mutableStateOf(false) }
    var showMoveThread by remember { mutableStateOf(false) }
    var showDeleteThread by remember { mutableStateOf(false) }
    val listState = rememberRestorableListState(
        ready = thread != null && posts.isNotEmpty(),
        resetKey = "thread-$threadId",
        restore = focusPostId == null && !initialUnread
    )
    val sentinelVisible by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == "infinite-sentinel" } }
    }
    ScreenReadyWhen(!loading || error != null)

    androidx.compose.runtime.DisposableEffect(threadId) {
        onDispose {
            thread = null
            posts = emptyList()
            postPages = emptyMap()
            reactorStrips = emptyMap()
            replyText = ""
            replyAttachmentKey = null
            editingPost = null
            editText = ""
            editAttachmentKey = null
            reportPost = null
            deletePost = null
            warnPost = null
            warnings = emptyList()
            reactions = emptyList()
            reactorPost = null
            reactorUsers = emptyList()
            reactorLoading = false
            bookmarkPending = emptySet()
            showThreadMenu = false
            showEditThread = false
            showMoveThread = false
            showDeleteThread = false
        }
    }

    LaunchedEffect(infiniteScroll) {
        scrollArmed = infiniteScroll == "on"
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) userGestured = true
    }

    fun reloadCurrent(force: Boolean = true) {
        if (force) graph.api.invalidateThreadCache(threadId)
        pageRequest = page
        reload++
    }

    fun loadMore(force: Boolean = false) {
        if (loading || loadingMore || page >= pagination.lastPage) return
        if (!force && loadMoreError != null) return
        val requestPage = page
        val generation = reload
        val next = requestPage + 1
        loadingMore = true
        scope.launch {
            try {
                val res = graph.api.threadPosts(threadId, next)
                if (page != requestPage || reload != generation) return@launch
                val list = Post.list(res)
                val existing = posts.mapTo(HashSet<Long>()) { it.postId }
                posts = posts + list.filterNot { it.postId in existing }
                val p = Pagination.from(res.obj("pagination"))
                val loadedPage = p.currentPage.takeIf { it > 0 } ?: next
                pagination = p
                page = if (list.isEmpty()) p.lastPage else loadedPage
                postPages = postPages + list.associate { it.postId to loadedPage }
                loadMoreError = null
                val t = thread
                if (t != null && session.loggedIn && t.isUnread) {
                    val cutoff = list.maxOfOrNull { it.postDate } ?: 0L
                    if (cutoff > 0L) {
                        try { graph.api.markThreadRead(threadId, cutoff) } catch (_: Exception) { }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (page == requestPage && reload == generation) {
                    loadMoreError = e.message ?: "Không tải được trang ${next}."
                }
            } finally {
                if (reload == generation) loadingMore = false
            }
        }
    }

    LaunchedEffect(threadId) {
        page = initialPage
        pageRequest = initialPage
        localFocusId = 0L
        unreadResolved = !initialUnread
    }

    LaunchedEffect(threadId, pageRequest, reload) {
        loading = true
        error = null
        loadMoreError = null
        loadingMore = false
        scrollArmed = infiniteScroll == "on"
        userGestured = false
        try {
            var requestPage = pageRequest
            reactorStrips = emptyMap()
            if (!unreadResolved) {
                unreadResolved = true
                try {
                    val target = graph.api.resolveUnreadTarget(threadId)
                    if (target.postId != null) localFocusId = target.postId
                    if (target.page > 1) {
                        requestPage = target.page
                        page = target.page
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { }
            }
            val res = graph.api.thread(threadId, requestPage)
            val t = Thread.from(res.obj("thread"))
            thread = t
            if (t != null && t.nodeId > 0L && t.forumTitle.isNotBlank()) {
                onForumInfo(t.nodeId, t.forumTitle)
            }
            val list = Post.list(res)
            posts = list
            val pg = Pagination.from(res.obj("pagination"))
            pagination = pg
            topPagination = pg
            val loadedPage = pg.currentPage.takeIf { it > 0 } ?: pageRequest
            page = loadedPage
            postPages = list.associate { it.postId to loadedPage }
            if (t != null && session.loggedIn) {
                if (t.isUnread) {
                    val cutoff = list.maxOfOrNull { it.postDate } ?: 0L
                    if (cutoff > 0L) {
                        try { graph.api.markThreadRead(threadId, cutoff) } catch (_: Exception) { }
                    }
                }
            }
            if (reactions.isEmpty()) {
                try { reactions = graph.catalogs.reactions() } catch (_: Exception) { }
            }
            if (session.loggedIn && session.me?.canWarn == true && warnings.isEmpty()) {
                try {
                    val w = graph.api.warnings()
                    warnings = w.objList("warnings")
                } catch (_: Exception) { }
            }
            if (effectiveFocus != null && list.none { it.postId == effectiveFocus } && pg.lastPage > 1) {
                try {
                    val postRes = graph.api.post(effectiveFocus)
                    val postObj = postRes.obj("post") ?: postRes
                    val position = postObj.int("position")
                    val perPage = pg.perPage.takeIf { it > 0 } ?: 20
                    val targetPage = (position / perPage) + 1
                    if (targetPage in 1..pg.lastPage && targetPage != pageRequest) {
                        page = targetPage
                        pageRequest = targetPage
                        reload++
                    }
                } catch (_: Exception) { }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được chủ đề."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(
        sentinelVisible,
        scrollArmed,
        userGestured,
        infiniteScroll,
        pagination.lastPage,
        loadMoreError
    ) {
        if (sentinelVisible && userGestured && scrollArmed && infiniteScroll != "off" &&
            page < pagination.lastPage && loadMoreError == null && !loadingMore
        ) {
            loadMore()
        }
    }

    LaunchedEffect(posts, listState) {
        if (restored || posts.isEmpty()) return@LaunchedEffect
        if (restorePostId == 0L) {
            restorePostId = effectiveFocus ?: (if (resumeEnabled) resumePostId.takeIf { it > 0L } else null) ?: 0L
            restoreOffset = if (restorePostId == resumePostId) resumeScrollOffset else 0
        }
        val target = restorePostId.takeIf { it > 0L }
        if (target == null) {
            restored = true
            return@LaunchedEffect
        }
        val offset = restoreOffset
        withFrameNanos { }
        val index = posts.indexOfFirst { it.postId == target }
        if (index >= 0) {
            try {
                listState.scrollToItem(index + 1, offset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, e.message ?: "Không khôi phục được vị trí bài viết.")
            }
        }
        restorePostId = target
        restoreOffset = offset
        restored = true
    }

    LaunchedEffect(posts, pagination.perPage, threadId, screenActive, restored, resumeEnabled) {
        if (!resumeEnabled || !screenActive || posts.isEmpty() || !restored) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            val last = visible.lastOrNull { it.key is Long }
            val postId = last?.key as? Long ?: return@snapshotFlow null
            val post = posts.firstOrNull { it.postId == postId } ?: return@snapshotFlow null
            val perPage = pagination.perPage.takeIf { it > 0 } ?: 20
            val postPage = if (post.position >= 0) (post.position / perPage) + 1 else page
            Triple(postPage, postId, 0)
        }
            .distinctUntilChanged()
            .collect { value ->
                if (value != null) {
                    restorePostId = value.second
                    onReadingPosition(value.first, value.second, value.third)
                }
            }
    }

    LaunchedEffect(reactorNames) {
        if (!reactorNames) reactorStrips = emptyMap()
    }

    LaunchedEffect(replyFocusRequest) {
        if (replyFocusRequest <= 0) return@LaunchedEffect
        withFrameNanos { }
        try {
            val info = listState.layoutInfo
            if (info.visibleItemsInfo.none { it.key == "reply" }) {
                val replyIndex = (info.totalItemsCount - 2).coerceAtLeast(0)
                listState.animateScrollToItem(replyIndex)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { }
    }

    LaunchedEffect(replyFocused) {
        if (!replyFocused) return@LaunchedEffect
        try {
            var previousHeight = 0
            snapshotFlow { listState.layoutInfo.viewportSize.height }
                .distinctUntilChanged()
                .collectLatest { height ->
                    val first = previousHeight == 0
                    val keyboardOpened = previousHeight > 0 && height < previousHeight
                    previousHeight = height
                    if ((!first && !keyboardOpened) || height <= 0) return@collectLatest
                    withFrameNanos { }
                    val total = listState.layoutInfo.totalItemsCount
                    if (total > 0) listState.scrollToItem(total - 1)
                    withFrameNanos { }
                    val after = listState.layoutInfo
                    val replyItem = after.visibleItemsInfo.firstOrNull { it.key == "reply" }
                    if (replyItem != null) {
                        val overlap = replyItem.offset + replyItem.size - after.viewportEndOffset
                        if (overlap > 0) listState.scrollBy(overlap.toFloat())
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { }
    }

    fun appendQuote(post: Post) {
        if (!session.loggedIn) {
            toast(context, "Đăng nhập để trả lời.")
            return
        }
        val block = BbCode.quoteBlock(post)
        replyText = if (replyText.isBlank()) "$block\n" else "${replyText.trimEnd()}\n$block\n"
        replyFocusRequest += 1
    }

    fun sendReply() {
        if (replyText.isBlank() || sending) return
        scope.launch {
            sending = true
            try {
                val created = graph.api.createPost(threadId, replyText, replyAttachmentKey)
                replyText = ""
                replyAttachmentKey = null
                toast(context, "Đã gửi trả lời.")
                val createdPost = Post.from(created.obj("post") ?: created)
                if (createdPost != null) {
                    posts = posts + createdPost
                    postPages = postPages + (createdPost.postId to page)
                }
                val pg = Pagination.from(created.obj("pagination"))
                if (pg.lastPage > 0) pagination = pg
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, e.message ?: "Gửi trả lời thất bại.")
            } finally {
                sending = false
            }
        }
    }

    fun react(post: Post, reactionId: Int) {
        if (!session.loggedIn) {
            toast(context, "Đăng nhập để bày tỏ cảm xúc.")
            return
        }
        scope.launch {
            try {
                val res = graph.api.react(post.postId, reactionId)
                val action = res.str("action")
                reactorStrips = reactorStrips - post.postId
                posts = posts.map { p ->
                    if (p.postId != post.postId) p else {
                        val counts = p.reactionCounts.toMutableMap()
                        val previous = p.visitorReactionId
                        fun decrement(id: Int) {
                            if (id <= 0) return
                            val key = id.toString()
                            val value = (counts[key] ?: 0) - 1
                            if (value <= 0) counts.remove(key) else counts[key] = value
                        }
                        if (action == "delete") {
                            decrement(previous)
                            p.copy(reactionCounts = counts, visitorReactionId = 0)
                        } else {
                            if (previous == reactionId) {
                                decrement(reactionId)
                                p.copy(reactionCounts = counts, visitorReactionId = 0)
                            } else {
                                decrement(previous)
                                counts[reactionId.toString()] = (counts[reactionId.toString()] ?: 0) + 1
                                p.copy(reactionCounts = counts, visitorReactionId = reactionId)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, e.message ?: "Không thả được cảm xúc.")
            }
        }
    }

    fun bookmark(post: Post) {
        if (!session.loggedIn) {
            toast(context, "Đăng nhập để đánh dấu bài viết.")
            return
        }
        if (post.postId in bookmarkPending) return
        val next = !post.isBookmarked
        bookmarkPending = bookmarkPending + post.postId
        scope.launch {
            try {
                graph.api.bookmarkPost(post.postId, next)
                posts = posts.map { if (it.postId == post.postId) it.copy(isBookmarked = next) else it }
                toast(context, if (next) "Đã đánh dấu bài viết" else "Đã bỏ đánh dấu")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, e.message ?: "Không cập nhật được đánh dấu")
            } finally {
                bookmarkPending = bookmarkPending - post.postId
            }
        }
    }

    fun loadReactors(post: Post) {
        reactorPost = post
        reactorLoading = true
        reactorUsers = emptyList()
        scope.launch {
            try {
                val res = graph.api.postReactions(post.postId)
                reactorUsers = res.objList("users").map {
                    ReactionUser(
                        userId = it.long("user_id"),
                        username = it.str("username"),
                        reactionId = it.int("reaction_id"),
                        reactionTitle = it.str("reaction_title"),
                        avatarUrl = it.str("avatar_url")
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, e.message ?: "Không tải được danh sách cảm xúc.")
            } finally {
                reactorLoading = false
            }
        }
    }

    fun capReactorStrips() {
        if (reactorStrips.size <= 240) return
        reactorStrips = reactorStrips.entries.drop(reactorStrips.size - 200).associate { it.key to it.value }
    }

    fun loadReactorStrip(postId: Long) {
        if (reactorStrips.containsKey(postId)) return
        reactorStrips = reactorStrips + (postId to ReactorStrip(loading = true, users = emptyList()))
        capReactorStrips()
        scope.launch {
            val users = try {
                val res = graph.api.postReactions(postId)
                res.objList("users").map {
                    ReactionUser(
                        userId = it.long("user_id"),
                        username = it.str("username"),
                        reactionId = it.int("reaction_id"),
                        reactionTitle = it.str("reaction_title"),
                        avatarUrl = it.str("avatar_url")
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            reactorStrips = reactorStrips + (postId to ReactorStrip(loading = false, users = users))
            capReactorStrips()
        }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = screenContentPadding(40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (loading && posts.isEmpty() && thread == null) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reloadCurrent() } }

        val t = thread
        if (t != null) {
            item {
                val headerFg = if (tv.isDark) tv.text else tv.blockHeaderFg
                val canModerate = session.loggedIn && t.canModerate
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = (if (t.prefixTitle.isNotBlank()) "[${t.prefixTitle}] " else "") + t.title,
                            color = headerFg,
                            fontSize = (19 * uiScale).sp,
                            lineHeight = (28.5 * uiScale).sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isPhone) {
                            Text(
                                text = "${Fmt.num(t.replyCount, fullNumbers != "off")} trả lời · ${Fmt.num(t.viewCount, fullNumbers != "off")} xem",
                                color = headerFg.copy(alpha = 0.9f),
                                fontSize = (13 * uiScale).sp,
                                maxLines = 1
                            )
                        }
                        if (canModerate) {
                            ThreadHeaderIcon(R.drawable.ic_settings, "Công cụ kiểm duyệt") { showThreadMenu = true }
                        }
                        if (!isPhone) {
                            ThreadHeaderIcon(
                                iconRes = if (t.isWatching) R.drawable.ic_eye_on else R.drawable.ic_eye_off,
                                description = if (t.isWatching) "Bỏ theo dõi chủ đề" else "Theo dõi chủ đề"
                            ) {
                                if (!session.loggedIn) toast(context, "Đăng nhập để theo dõi chủ đề.")
                                else scope.launch {
                                    try {
                                        graph.api.watchThread(threadId, !t.isWatching)
                                        thread = t.copy(isWatching = !t.isWatching)
                                        toast(context, if (!t.isWatching) "Đã theo dõi chủ đề." else "Đã bỏ theo dõi.")
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) { toast(context, e.message ?: "Lỗi theo dõi.") }
                                }
                            }
                        }
                    }
                    if (topPagination.lastPage > 1) {
                        PaginationBar(topPagination, onPage = { onOpenPage(it) }, compact = true)
                    }
                }
            }

            items(posts, key = { it.postId }, contentType = { "post" }) { post ->
                val filter = FilterEngine.matchingFilter(filters, "posts", t, post, "/t/$threadId")
                FilteredContent(filter = filter, noun = "bài viết") {
                    if (editingPost?.postId == post.postId) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tv.contentBg)
                                .padding(10.dp)
                        ) {
                            RichEditor(
                                value = editText,
                                onValueChange = { editText = it },
                                placeholder = "Nội dung bài viết (BBCode)…",
                                attachmentContext = mapOf("post_id" to post.postId),
                                onAttachmentKeyChange = { editAttachmentKey = it },
                                minLines = 5,
                                showAttach = true,
                                postAttachments = postAttachments + post.attachments.associateBy({ it.attachmentId }, { it })
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvButton("Lưu thay đổi", onClick = {
                                    scope.launch {
                                        try {
                                            val extra = editAttachmentKey?.let { key -> JSONObject().put("attachment_key", key) }
                                            val edited = graph.api.editPost(post.postId, editText, extra)
                                            val updated = Post.from(edited.obj("post") ?: edited)
                                            if (updated != null) {
                                                posts = posts.map { if (it.postId == post.postId) it.copy(
                                                    message = updated.message,
                                                    messageParsed = updated.messageParsed,
                                                    lastEditDate = updated.lastEditDate.takeIf { d -> d > 0L } ?: (System.currentTimeMillis() / 1000L),
                                                    attachments = updated.attachments.ifEmpty { it.attachments }
                                                ) else it }
                                            } else {
                                                posts = posts.map { if (it.postId == post.postId) it.copy(
                                                    message = editText,
                                                    messageParsed = "",
                                                    lastEditDate = System.currentTimeMillis() / 1000L
                                                ) else it }
                                            }
                                            editingPost = null
                                            editAttachmentKey = null
                                            toast(context, "Đã lưu bài viết.")
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) { toast(context, e.message ?: "Sửa bài thất bại.") }
                                    }
                                })
                                TvButton("Huỷ", onClick = { editingPost = null }, primary = false)
                            }
                        }
                    } else {
                        PostCard(
                            post = post,
                            reactions = reactions,
                            canWarn = session.me?.canWarn == true,
                            threadId = threadId,
                            threadTitle = t.title,
                            threadPage = postPages[post.postId] ?: page,
                            onUserClick = onOpenUser,
                            onOpenConversation = onOpenConversation,
                            onQuote = { appendQuote(post) },
                            onReply = { appendQuote(post) },
                            onEdit = if (post.canEdit) ({ editingPost = post; editText = post.message; editAttachmentKey = null }) else null,
                            onDelete = if (post.canSoftDelete) ({ deletePost = post }) else null,
                            onReport = {
                                if (!session.loggedIn) toast(context, "Đăng nhập để báo cáo.")
                                else { reportPost = post }
                            },
                            onWarn = if (warnings.isNotEmpty()) ({ warnPost = post }) else null,
                            onReact = { reactionId -> react(post, reactionId) },
                            onBookmark = { bookmark(post) },
                            bookmarkPending = post.postId in bookmarkPending,
                            onReactionsClick = { loadReactors(post) },
                            reactorStrip = reactorStrips[post.postId],
                            onLoadReactorStrip = { loadReactorStrip(post.postId) }
                        )
                    }
                }
            }

            item(key = "pager-bottom") {
                if (pagination.lastPage > 1) {
                    PaginationBar(
                        pagination,
                        onPage = { onOpenPage(it) },
                        compact = true,
                        showScrollArm = infiniteScroll == "manual" && page < pagination.lastPage,
                        scrollArmed = scrollArmed,
                        onScrollArm = {
                            if (!scrollArmed) {
                                scrollArmed = true
                                userGestured = true
                            }
                        }
                    )
                }
            }

            if (pagination.lastPage > 1 && infiniteScroll != "off" &&
                (page < pagination.lastPage || loadingMore || loadMoreError != null)
            ) {
                item(key = "infinite-sentinel") {
                    InfiniteScrollSentinel(
                        loading = loadingMore,
                        error = loadMoreError,
                        page = page,
                        lastPage = pagination.lastPage,
                        onRetry = {
                            loadMoreError = null
                            loadMore(force = true)
                        }
                    )
                }
            }

            item(key = "reply") {
                val hideReply = anonHideReply
                if (t.canReply && !hideReply) {
                    if (session.loggedIn) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tv.contentBg)
                                .padding(10.dp)
                        ) {
                            RichEditor(
                                value = replyText,
                                onValueChange = { replyText = it },
                                placeholder = "Nội dung trả lời (BBCode)…",
                                attachmentContext = mapOf("thread_id" to threadId),
                                onAttachmentKeyChange = { replyAttachmentKey = it },
                                onSubmit = { sendReply() },
                                submitLabel = "Gửi trả lời",
                                sending = sending,
                                minLines = 4,
                                focusRequest = replyFocusRequest,
                                onEditorFocusChanged = { replyFocused = it },
                                postAttachments = postAttachments
                            )
                        }
                    } else {
                        Block {
                            EmptyBox("Đăng nhập để trả lời chủ đề.")
                        }
                    }
                }
            }

            item(key = "footer-breadcrumbs") {
                val forumTitle = t.forumTitle.ifBlank { "Chủ đề" }
                val openForumClick: (() -> Unit)? = if (t.nodeId > 0L) {
                    { onOpenForum(t.nodeId, forumTitle) }
                } else null
                BreadcrumbTrail(
                    items = listOf(
                        BreadcrumbItem("Diễn đàn", onOpenHome),
                        BreadcrumbItem(forumTitle, openForumClick)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        } else if (!loading && error == null) {
            item { EmptyBox("Không tìm thấy chủ đề.") }
        }
    }
    if (scrollArmed && infiniteScroll != "off" && page < pagination.lastPage) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 72.dp)
                .size(38.dp)
                .clip(CircleShape)
                .background(tv.blockHeaderBg)
                .clickable { scrollArmed = false },
            contentAlignment = Alignment.Center
        ) {
            Text("✕", color = tv.onDark, fontSize = 16.sp)
        }
    }
    }

    val currentThread = thread
    if (currentThread != null) {
        if (showThreadMenu) {
            ThreadMenuDialog(
                thread = currentThread,
                onDismiss = { showThreadMenu = false },
                onEdit = { showThreadMenu = false; showEditThread = true },
                onMove = { showThreadMenu = false; showMoveThread = true },
                onDelete = { showThreadMenu = false; showDeleteThread = true },
                onOpenForum = { id, title -> showThreadMenu = false; onOpenForum(id, title) }
            )
        }
        if (showEditThread) {
            EditThreadDialog(
                thread = currentThread,
                onDismiss = { showEditThread = false },
                onSave = { title, open, sticky ->
                    scope.launch {
                        try {
                            val body = JSONObject()
                                .put("title", title)
                                .put("discussion_open", open)
                                .put("sticky", sticky)
                            val res = graph.api.updateThread(threadId, body)
                            val updated = Thread.from(res.obj("thread") ?: res)
                            if (updated != null) {
                                thread = updated
                            } else {
                                thread = thread?.copy(title = title, discussionOpen = open, sticky = sticky)
                            }
                            showEditThread = false
                            toast(context, "Đã cập nhật chủ đề.")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { toast(context, e.message ?: "Cập nhật thất bại.") }
                    }
                }
            )
        }
    }

    if (showMoveThread) {
        MoveThreadDialog(
            onDismiss = { showMoveThread = false },
            onMove = { target, alert ->
                scope.launch {
                    try {
                        val res = graph.api.moveThread(threadId, target, alert)
                        val moved = Thread.from(res.obj("thread") ?: res)
                        thread = moved ?: thread?.copy(nodeId = target)
                        showMoveThread = false
                        toast(context, "Đã di chuyển chủ đề.")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) { toast(context, e.message ?: "Di chuyển thất bại.") }
                }
            }
        )
    }

    if (deletePost != null) {
        DeletePostDialog(
            onDismiss = { deletePost = null },
            onConfirm = {
                val post = deletePost
                if (post != null) {
                    deletePost = null
                    scope.launch {
                        try {
                            graph.api.deletePost(post.postId)
                            graph.api.invalidateThreadCache(threadId)
                            posts = posts.filterNot { it.postId == post.postId }
                            toast(context, "Đã xoá bài viết.")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { toast(context, e.message ?: "Xoá bài thất bại.") }
                    }
                }
            }
        )
    }

    if (showDeleteThread) {
        DeleteThreadDialog(
            onDismiss = { showDeleteThread = false },
            onConfirm = {
                scope.launch {
                    try {
                        graph.api.deleteThread(threadId, starterAlert = false)
                        showDeleteThread = false
                        toast(context, "Đã xoá chủ đề.")
                        onBack()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) { toast(context, e.message ?: "Xoá thất bại.") }
                }
            }
        )
    }

    if (reportPost != null) {
        ReportPostDialog(
            onDismiss = { reportPost = null },
            onSend = { text ->
                val post = reportPost
                if (post != null) {
                    scope.launch {
                        try {
                            graph.api.reportPost(post.postId, text)
                            toast(context, "Đã gửi báo cáo.")
                            reportPost = null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { toast(context, e.message ?: "Báo cáo thất bại.") }
                    }
                }
            }
        )
    }

    if (warnPost != null) {
        WarnPostDialog(
            warnings = warnings,
            onDismiss = { warnPost = null },
            onWarn = { id ->
                val post = warnPost
                if (post != null) {
                    scope.launch {
                        try {
                            graph.api.warnPost(post.postId, id)
                            toast(context, "Đã cảnh cáo.")
                            warnPost = null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { toast(context, e.message ?: "Cảnh cáo thất bại.") }
                    }
                }
            }
        )
    }

    if (reactorPost != null) {
        ReactorsDialog(
            users = reactorUsers,
            reactions = reactions,
            loading = reactorLoading,
            onDismiss = {
                reactorPost = null
                reactorUsers = emptyList()
                reactorLoading = false
            }
        )
    }
}

@Composable
private fun InfiniteScrollSentinel(
    loading: Boolean,
    error: String?,
    page: Int,
    lastPage: Int,
    onRetry: () -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    Box(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            error != null -> Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Không tải được trang ${page + 1}. $error",
                    color = tv.dangerText,
                    fontSize = (12 * uiScale).sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Thử lại",
                    color = tv.link,
                    fontSize = (12 * uiScale).sp,
                    modifier = Modifier.clickable { onRetry() }.padding(6.dp)
                )
            }
            loading -> Text("Đang tải trang ${page + 1}…", color = tv.chromeDimmed, fontSize = (12 * uiScale).sp)
            else -> Text("Trang $page / $lastPage", color = tv.chromeDimmed, fontSize = (12 * uiScale).sp)
        }
    }
}

@Composable
private fun ThreadHeaderIcon(iconRes: Int, description: String, onClick: () -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = description,
            tint = if (tv.isDark) tv.text else tv.blockHeaderFg,
            modifier = Modifier.size(15.dp)
        )
    }
}
