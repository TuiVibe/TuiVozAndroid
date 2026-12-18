/** Forum index (node tree) screen. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.Node
import app.tuivoz.core.NodeCatalog
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.tvColors

@Composable
fun HomeScreen(
    onOpenForum: (Long, String) -> Unit,
    onOpenSearchForum: (Long, String) -> Unit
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
        } catch (e: Exception) {
            error = e.message ?: "Không tải được danh sách diễn đàn."
        } finally {
            loading = false
        }
    }

    when {
        loading && catalog == null -> LoadingBox(Modifier.fillMaxSize())
        error != null && catalog == null -> ErrorBox(error.orEmpty(), Modifier.fillMaxSize()) { reload++ }
        catalog != null -> {
            val cat = catalog!!

            LazyColumn(
                modifier = Modifier.fillMaxSize().background(tv.pageBg),
                contentPadding = PaddingValues(bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Block(title = "Diễn đàn", extra = "TuiVoz") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Chọn diễn đàn để xem chủ đề. Kéo để làm mới hoặc dùng thanh điều hướng phía trên.",
                                color = tv.dimmed,
                                fontSize = (13 * uiScale).sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "Làm mới",
                                color = tv.link,
                                fontSize = (13 * uiScale).sp,
                                modifier = Modifier.clickable { reload++ }.padding(6.dp)
                            )
                        }
                    }
                }
                val roots = cat.children(0L)
                items(roots.size) { index ->
                    val node = roots[index]
                    if (node.isCategory) {
                        CategoryBlock(node, cat, onOpenForum, onOpenSearchForum)
                    } else {
                        Block {
                            NodeRow(node, emptyList(), onOpenForum, onOpenSearchForum)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBlock(
    node: Node,
    catalog: NodeCatalog,
    onOpenForum: (Long, String) -> Unit,
    onOpenSearchForum: (Long, String) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val kids = catalog.children(node.nodeId)
    val direct = kids.filterNot { it.isCategory }
    val nested = kids.filter { it.isCategory }
    Block(title = node.title) {
        Column {
            direct.forEachIndexed { index, child ->
                NodeRow(child, catalog.children(child.nodeId).filterNot { it.isCategory }, onOpenForum, onOpenSearchForum)
                if (index != direct.lastIndex) DividerLine()
            }
            nested.forEach { cat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.contentBgAlt)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(cat.title, color = tv.text, fontSize = (15 * uiScale).sp, fontWeight = FontWeight.Medium)
                }
                val nestedKids = catalog.children(cat.nodeId).filterNot { it.isCategory }
                nestedKids.forEachIndexed { index, child ->
                    NodeRow(child, catalog.children(child.nodeId).filterNot { it.isCategory }, onOpenForum, onOpenSearchForum)
                    if (index != nestedKids.lastIndex) DividerLine()
                }
            }
        }
    }
}

@Composable
private fun NodeRow(
    node: Node,
    subForums: List<Node>,
    onOpenForum: (Long, String) -> Unit,
    onOpenSearchForum: (Long, String) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val open: () -> Unit = {
        if (node.isSearchForum) onOpenSearchForum(node.nodeId, node.title) else onOpenForum(node.nodeId, node.title)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(tv.blockHeaderBg, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (node.isSearchForum) "🔍" else "💬",
                    fontSize = (16 * uiScale).sp,
                    color = tv.onDark
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    node.title,
                    color = if (tv.isDark) tv.text else tv.link,
                    fontSize = (17 * uiScale).sp,
                    fontWeight = FontWeight.Medium
                )
                if (node.description.isNotBlank()) {
                    Text(
                        node.description,
                        color = tv.dimmed,
                        fontSize = (13 * uiScale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (subForums.isNotEmpty()) {
                    Text(
                        "Diễn đàn con: " + subForums.joinToString(" · ") { it.title },
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("Chủ đề  ${Fmt.num(node.discussionCount)}", color = tv.text, fontSize = (12 * uiScale).sp)
                Text("Bài viết  ${Fmt.num(node.messageCount)}", color = tv.dimmed, fontSize = (12 * uiScale).sp)
            }
        }
        if (node.lastThreadId > 0L) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Mới: ${node.lastThreadTitle}",
                    color = tv.link,
                    fontSize = (12 * uiScale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    " · ${Fmt.timeAgo(node.lastPostDate)} · ${node.lastPostUsername}",
                    color = tv.dimmed,
                    fontSize = (11 * uiScale).sp,
                    maxLines = 1
                )
            }
        }
    }
}
