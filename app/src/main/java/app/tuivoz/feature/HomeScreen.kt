/** Forum index (node tree) screen. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.Node
import app.tuivoz.core.NodeCatalog
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.screenContentPadding
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException

private data class HomeBlock(val id: String, val title: String?, val nodes: List<Node>)

private fun buildHomeBlocks(catalog: NodeCatalog): List<HomeBlock> {
    val out = ArrayList<HomeBlock>()
    fun addCategory(node: Node) {
        val kids = catalog.children(node.nodeId)
        out.add(HomeBlock("category-${node.nodeId}", node.title, kids.filterNot { it.isCategory }))
        kids.filter { it.isCategory }.forEach { addCategory(it) }
    }
    catalog.children(0L).forEach { node ->
        if (node.isCategory) addCategory(node) else out.add(HomeBlock("node-${node.nodeId}", null, listOf(node)))
    }
    return out
}

@Composable
fun HomeScreen(
    onOpenForum: (Long, String) -> Unit,
    onOpenSearchForum: (Long, String) -> Unit,
    onOpenThread: (Long) -> Unit = {}
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val graph = TuiVozApp.graph
    var catalog by remember { mutableStateOf<NodeCatalog?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        try {
            catalog = graph.catalogs.nodes(force = reload > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được danh sách diễn đàn."
        } finally {
            loading = false
        }
    }

    ScreenReadyWhen(catalog != null || (!loading && error != null))

    when {
        loading && catalog == null -> LoadingBox(Modifier.fillMaxSize())
        error != null && catalog == null -> ErrorBox(error.orEmpty(), Modifier.fillMaxSize()) { reload++ }
        catalog != null -> {
            val blocks = remember(catalog) { buildHomeBlocks(catalog!!) }
            val listState = rememberRestorableListState(ready = true, resetKey = "home")

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().background(tv.pageBg),
                contentPadding = screenContentPadding(40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(
                    items = blocks,
                    key = { block -> block.id },
                    contentType = { "home-block" }
                ) { block ->
                    Block(title = block.title) {
                        Column {
                            block.nodes.forEachIndexed { rowIndex, node ->
                                NodeRow(node, onOpenForum, onOpenSearchForum, onOpenThread)
                                if (rowIndex != block.nodes.lastIndex) DividerLine(color = tv.border)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeRow(
    node: Node,
    onOpenForum: (Long, String) -> Unit,
    onOpenSearchForum: (Long, String) -> Unit,
    onOpenThread: (Long) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val openForum: () -> Unit = {
        if (node.isSearchForum) onOpenSearchForum(node.nodeId, node.title) else onOpenForum(node.nodeId, node.title)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { openForum() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.width(46.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Icon(
                    painter = painterResource(if (node.isSearchForum) R.drawable.ic_search else R.drawable.ic_comments),
                    contentDescription = null,
                    tint = if (node.isUnread) Color(0xFFFFBA8C) else tv.nodeIcon,
                    modifier = Modifier.size(36.dp)
                )
            }
            Text(
                node.title,
                color = if (tv.isDark) tv.text else tv.link,
                fontSize = (16 * uiScale).sp,
                lineHeight = (21.6 * uiScale).sp,
                fontWeight = if (node.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        if (node.lastThreadId > 0L) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 46.dp, top = 4.dp)
            ) {
                Text(
                    node.lastThreadTitle,
                    color = if (tv.isDark) tv.text else tv.link,
                    fontSize = (14 * uiScale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenThread(node.lastThreadId) }
                )
                Row {
                    Text(
                        Fmt.timeAgo(node.lastPostDate),
                        color = tv.dimmed,
                        fontSize = (13 * uiScale).sp,
                        maxLines = 1
                    )
                    if (node.lastPostUsername.isNotBlank()) {
                        Text(" · ", color = tv.dimmed, fontSize = (13 * uiScale).sp)
                        Text(
                            node.lastPostUsername,
                            color = tv.dimmed,
                            fontSize = (13 * uiScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            Text(
                "Chưa có bài viết",
                color = tv.dimmed,
                fontSize = (13 * uiScale).sp,
                modifier = Modifier.padding(start = 46.dp, top = 4.dp)
            )
        }
    }
}
