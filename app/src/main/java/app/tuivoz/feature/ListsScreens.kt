/** Bookmarks and watched-thread list screens. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Fmt
import app.tuivoz.core.Pagination
import app.tuivoz.core.Post
import app.tuivoz.core.SearchResultRow
import app.tuivoz.core.Thread
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.filters.FilterEngine
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.screenContentPadding
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.FilteredContent
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.PaginationBar
import app.tuivoz.ui.components.ThreadRow
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException

private val whitespaceRe = Regex("\\s+")

@Composable
fun BookmarksScreen(
    onOpenThread: (Long, Long) -> Unit,
    onOpenUser: (Long) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val graph = TuiVozApp.graph
    val filters by graph.filters.filters.collectAsState()
    var rows by remember { mutableStateOf<List<SearchResultRow>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.bookmarks(page)
            rows = res.objList("bookmarks").mapNotNull { item ->
                val postObj = item.obj("Post") ?: item.obj("post") ?: item
                val post = Post.from(postObj) ?: return@mapNotNull null
                val threadObj = postObj.obj("Thread") ?: postObj.obj("thread") ?: item.obj("Thread")
                SearchResultRow(post, Thread.from(threadObj))
            }
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được bài đánh dấu."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && rows.isNotEmpty(),
        resetKey = "bookmarks-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = screenContentPadding(40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && rows.isEmpty()) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        item {
            Block(title = "Bài viết đã đánh dấu", extra = "${Fmt.num(pagination.total)} bài") {
                Column {
                    if (rows.isEmpty() && !loading) EmptyBox("Chưa đánh dấu bài nào.")
                    rows.forEachIndexed { index, row ->
                        val post = row.post
                        val thread = row.thread
                        val filter = FilterEngine.matchingFilter(filters, "posts", thread, post, "/bookmarks")
                        FilteredContent(filter = filter, noun = "bài viết") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val threadId = thread?.threadId ?: post.threadId
                                        if (threadId > 0L) onOpenThread(threadId, post.postId)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Avatar(user = post.user, size = 36.dp, onClick = if (post.userId > 0) ({ onOpenUser(post.userId) }) else null)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        thread?.title?.ifBlank { "Bài #${post.postId}" } ?: "Bài #${post.postId}",
                                        color = tv.link,
                                        fontSize = (15 * uiScale).sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${post.username} · ${Fmt.timeAgo(post.postDate)}",
                                        color = tv.dimmed,
                                        fontSize = (12 * uiScale).sp
                                    )
                                    Text(
                                        BbCode.toPlain(post.message).replace(whitespaceRe, " ").take(220),
                                        color = tv.dimmed2,
                                        fontSize = (13 * uiScale).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp)
                                    )
                                }
                            }
                        }
                        if (index != rows.lastIndex) DividerLine()
                    }
                }
            }
        }
        item { PaginationBar(pagination, onPage = { page = it }) }
    }
}

@Composable
fun WatchedScreen(
    onOpenThread: (Long, Int) -> Unit,
    onOpenUnread: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit
) {
    val tv = tvColors()
    val graph = TuiVozApp.graph
    val filters by graph.filters.filters.collectAsState()
    var threads by remember { mutableStateOf<List<Thread>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.watched(page)
            threads = Thread.list(res)
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được chủ đề theo dõi."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && threads.isNotEmpty(),
        resetKey = "watched-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = screenContentPadding(40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && threads.isEmpty()) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        item {
            Block(title = "Chủ đề đang theo dõi", extra = "${Fmt.num(pagination.total)} chủ đề") {
                Column {
                    if (threads.isEmpty() && !loading) EmptyBox("Chưa theo dõi chủ đề nào.")
                    threads.forEachIndexed { index, thread ->
                        val filter = FilterEngine.matchingFilter(filters, "threads", thread, null, "/watched")
                        FilteredContent(filter = filter, noun = "chủ đề") {
                            ThreadRow(
                                thread = thread,
                                showForum = true,
                                onClick = { onOpenThread(thread.threadId, 1) },
                                onOpenPage = onOpenThread,
                                onOpenUnread = onOpenUnread,
                                onUserClick = onOpenUser,
                                onOpenConversation = onOpenConversation
                            )
                        }
                        if (index != threads.lastIndex) DividerLine()
                    }
                }
            }
        }
        item { PaginationBar(pagination, onPage = { page = it }) }
    }
}
