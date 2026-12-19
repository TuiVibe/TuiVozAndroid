/** Forum thread list + new threads feed screens. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.NodeCatalog
import app.tuivoz.core.Pagination
import app.tuivoz.core.Thread
import app.tuivoz.core.obj
import app.tuivoz.core.str
import app.tuivoz.filters.FilterEngine
import app.tuivoz.settings.LocalUiScale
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

@Composable
fun ForumScreen(
    nodeId: Long,
    isSearchForum: Boolean,
    onOpenThread: (Long, Int) -> Unit,
    onOpenUnread: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenForum: (Long, String) -> Unit,
    onOpenSearchForum: (Long, String) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val graph = TuiVozApp.graph
    val filters by graph.filters.filters.collectAsState()
    var title by remember { mutableStateOf("") }
    var sticky by remember { mutableStateOf<List<Thread>>(emptyList()) }
    var threads by remember { mutableStateOf<List<Thread>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf<NodeCatalog?>(null) }

    LaunchedEffect(nodeId, page, reload) {
        loading = true
        error = null
        try {
            if (isSearchForum) {
                val nodeRes = graph.api.searchForum(nodeId)
                val listRes = graph.api.searchForumThreads(nodeId, page)
                val node = nodeRes.obj("search_forum") ?: nodeRes
                title = node.str("title")
                val all = Thread.list(listRes)
                sticky = all.filter { it.sticky }
                threads = all.filterNot { it.sticky }
                pagination = Pagination.from(listRes.obj("pagination"))
            } else {
                val forumRes = graph.api.forum(nodeId)
                val listRes = graph.api.forumThreads(nodeId, page)
                val forum = forumRes.obj("forum") ?: forumRes
                title = forum.str("title")
                sticky = Thread.list(listRes, "sticky")
                threads = Thread.list(listRes)
                pagination = Pagination.from(listRes.obj("pagination"))
                if (catalog == null) {
                    try { catalog = graph.catalogs.nodes() } catch (_: Exception) { }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được chủ đề."
        } finally {
            loading = false
        }
    }

    val subForums = remember(catalog, nodeId) {
        catalog?.children(nodeId)?.filterNot { it.isCategory } ?: emptyList()
    }

    val listState = rememberRestorableListState(
        ready = !loading && (threads.isNotEmpty() || sticky.isNotEmpty()),
        resetKey = "forum-$nodeId-$isSearchForum-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && threads.isEmpty() && sticky.isEmpty()) {
            item { LoadingBox() }
        }
        if (error != null) {
            item { ErrorBox(error.orEmpty()) { reload++ } }
        }
        if (!loading || threads.isNotEmpty() || sticky.isNotEmpty()) {
            if (subForums.isNotEmpty()) {
                item {
                    Block {
                        Column {
                            subForums.forEachIndexed { index, node ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (node.isSearchForum) onOpenSearchForum(node.nodeId, node.title)
                                            else onOpenForum(node.nodeId, node.title)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(node.title, color = if (tv.isDark) tv.text else tv.link, fontSize = (16 * uiScale).sp, modifier = Modifier.weight(1f))
                                }
                                if (index != subForums.lastIndex) DividerLine(color = tv.border)
                            }
                        }
                    }
                }
            }
            item {
                Block(
                    title = title.ifBlank { if (isSearchForum) "Diễn đàn tổng hợp" else "Chủ đề" },
                    extra = "${Fmt.num(pagination.total)} chủ đề"
                ) {
                    Column {
                        if (sticky.isEmpty() && threads.isEmpty() && !loading) {
                            EmptyBox("Chưa có chủ đề nào.")
                        }
                        val path = "/f/$nodeId"
                        val ordered = sticky + threads
                        ordered.forEachIndexed { index, thread ->
                            val filter = FilterEngine.matchingFilter(filters, "threads", thread, null, path)
                            FilteredContent(filter = filter, noun = "chủ đề") {
                                ThreadRow(
                                    thread = thread,
                                    sticky = thread.sticky,
                                    showForum = isSearchForum,
                                    onClick = { onOpenThread(thread.threadId, 1) },
                                    onOpenPage = onOpenThread,
                                    onOpenUnread = onOpenUnread,
                                    onUserClick = onOpenUser,
                                    onOpenConversation = onOpenConversation
                                )
                            }
                            if (index != ordered.lastIndex) DividerLine()
                        }
                    }
                }
            }
            item {
                PaginationBar(pagination, onPage = { page = it }, compact = true)
            }
        }
    }
}

@Composable
fun NewThreadsScreen(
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
            val res = graph.api.threads(page, "post_date")
            threads = Thread.list(res)
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được bài mới."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && threads.isNotEmpty(),
        resetKey = "new-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && threads.isEmpty()) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        item {
            Block(title = "Bài mới", extra = "${Fmt.num(pagination.total)} chủ đề") {
                Column {
                    if (threads.isEmpty() && !loading) EmptyBox("Chưa có bài mới.")
                    threads.forEachIndexed { index, thread ->
                        val filter = FilterEngine.matchingFilter(filters, "threads", thread, null, "/new")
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
        item { PaginationBar(pagination, onPage = { page = it }, compact = true) }
    }
}
