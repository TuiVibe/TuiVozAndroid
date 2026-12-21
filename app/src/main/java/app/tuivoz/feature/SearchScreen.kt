/** Search form and results screens. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import app.tuivoz.data.findUserByName
import app.tuivoz.data.searchIdFrom
import app.tuivoz.filters.FilterEngine
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.screenContentPadding
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.ChoiceChip
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.FilteredContent
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.PaginationBar
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private val searchWhitespaceRe = Regex("\\s+")

@Composable
fun SearchScreen(onResults: (Long, String, String) -> Unit) {
    val tv = tvColors()
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    var keywords by remember { mutableStateOf("") }
    var member by remember { mutableStateOf("") }
    var searchType by remember { mutableStateOf("post") }
    var order by remember { mutableStateOf("date") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ScreenReadyWhen(true)

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = screenContentPadding(40.dp)
    ) {
        item {
            Block(title = "Tìm kiếm") {
                Column(Modifier.padding(12.dp)) {
                    TvTextField(
                        value = keywords,
                        onValueChange = { keywords = it },
                        label = "Từ khoá",
                        placeholder = "Nhập từ khoá…",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    TvTextField(
                        value = member,
                        onValueChange = { member = it },
                        label = "Bởi thành viên (tuỳ chọn)",
                        placeholder = "Tên tài khoản",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Loại tìm kiếm", color = tv.dimmed, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChoiceChip("Bài viết", searchType == "post") { searchType = "post" }
                        ChoiceChip("Chủ đề", searchType == "thread") { searchType = "thread" }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChoiceChip("Mới nhất", order == "date") { order = "date" }
                        ChoiceChip("Liên quan", order == "relevance") { order = "relevance" }
                    }
                    if (!error.isNullOrBlank()) {
                        Text(error.orEmpty(), color = tv.dangerText, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    TvButton(
                        text = if (busy) "Đang tìm…" else "Tìm kiếm",
                        onClick = {
                            val kw = keywords.trim()
                            val m = member.trim()
                            if (kw.isBlank() && m.isBlank()) {
                                error = "Nhập từ khoá hoặc tên thành viên."
                                return@TvButton
                            }
                            if (kw.isNotBlank() && m.isNotBlank()) {
                                error = "API không hỗ trợ kết hợp từ khoá với thành viên. Hãy tìm riêng từng loại."
                                return@TvButton
                            }
                            scope.launch {
                                busy = true
                                error = null
                                try {
                                    val searchId: Long
                                    if (m.isNotBlank()) {
                                        val exact = graph.api.findUserByName(m)
                                        val created = graph.api.searchMember(exact.userId, if (searchType == "thread") "thread" else "post")
                                        searchId = searchIdFrom(created) ?: throw IllegalStateException("Không tạo được tìm kiếm.")
                                        onResults(searchId, kw, m)
                                    } else {
                                        val body = JSONObject().put("keywords", kw).put("search_type", searchType).put("order", order)
                                        val created = graph.api.search(body)
                                        searchId = searchIdFrom(created) ?: throw IllegalStateException("Không tạo được tìm kiếm.")
                                        onResults(searchId, kw, "")
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = e.message ?: "Tìm kiếm thất bại."
                                    toast(context, error.orEmpty())
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Tìm kiếm nâng cao đầy đủ có thể mở qua Cài đặt → Forum → Trang tìm kiếm nâng cao.",
                        color = tv.dimmed,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
fun SearchResultsScreen(
    searchId: Long,
    query: String,
    member: String,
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

    LaunchedEffect(searchId, page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.searchResults(searchId, page)
            rows = res.objList("results").mapNotNull { item ->
                val resultObj = item.obj("result") ?: item
                val post = Post.from(resultObj) ?: return@mapNotNull null
                val thread = Thread.from(resultObj.obj("Thread") ?: item.obj("Thread"))
                SearchResultRow(post, thread)
            }
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được kết quả."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && rows.isNotEmpty(),
        resetKey = "search-$searchId-$page"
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
            Block(title = "Kết quả cho “${member.ifBlank { query }}”", extra = "${Fmt.num(pagination.total)} kết quả") {
                Column {
                    if (rows.isEmpty() && !loading) EmptyBox("Không có kết quả.")
                    rows.forEachIndexed { index, row ->
                        val filter = FilterEngine.matchingFilter(filters, "posts", row.thread, row.post, "/search")
                        FilteredContent(filter = filter, noun = "bài viết") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val threadId = row.thread?.threadId ?: row.post.threadId
                                        if (threadId > 0L) onOpenThread(threadId, row.post.postId)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    row.thread?.title?.ifBlank { "Bài #${row.post.postId}" } ?: "Bài #${row.post.postId}",
                                    color = tv.link,
                                    fontSize = (15 * uiScale).sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        row.post.username,
                                        color = tv.link,
                                        fontSize = (12 * uiScale).sp,
                                        modifier = Modifier.clickable { if (row.post.userId > 0) onOpenUser(row.post.userId) }
                                    )
                                    Text(" · ${Fmt.timeAgo(row.post.postDate)}", color = tv.dimmed, fontSize = (12 * uiScale).sp)
                                }
                                Text(
                                    BbCode.toPlain(row.post.message).replace(searchWhitespaceRe, " ").take(240),
                                    color = tv.dimmed2,
                                    fontSize = (13 * uiScale).sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 3.dp)
                                )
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
