/** Web-style member profile popup card. */
package app.tuivoz.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.User
import app.tuivoz.core.int
import app.tuivoz.core.long
import app.tuivoz.core.obj
import app.tuivoz.data.conversationIdFrom
import app.tuivoz.settings.LocalUiScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun MemberCardPopup(
    userId: Long,
    fallbackUser: User? = null,
    onDismiss: () -> Unit,
    onOpenProfile: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit = {}
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val graph = TuiVozApp.graph
    val settings by graph.settings.settings.collectAsState()
    var user by remember(userId) { mutableStateOf(fallbackUser) }
    var loading by remember(userId) { mutableStateOf(fallbackUser == null) }
    var showCompose by remember(userId) { mutableStateOf(false) }
    var dmTitle by remember { mutableStateOf("") }
    var dmText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(userId) {
        loading = true
        try {
            val res = graph.api.user(userId)
            val fetched = User.from(res.obj("user"))
            if (fetched != null) user = fetched
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep fallback data already shown.
        } finally {
            loading = false
        }
    }

    val config = LocalConfiguration.current
    val cardWidth = minOf(360.dp, (config.screenWidthDp - 16).coerceAtLeast(200).dp)
    val cardMaxHeight = (config.screenHeightDp - 16).coerceAtLeast(160).dp
    val display = user
    val banned = rememberBannedMark(userId, display, onDemand = true)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .width(cardWidth)
                    .heightIn(max = cardMaxHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { },
                shape = RoundedCornerShape(4.dp),
                color = tv.contentBg,
                border = BorderStroke(1.dp, tv.border),
                shadowElevation = 8.dp
            ) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (display == null) {
                        if (loading) LoadingBox()
                        else EmptyBox("Không tải được thông tin thành viên.")
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tv.quoteBg)
                                .padding(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Avatar(
                                user = display,
                                size = 80.dp,
                                onClick = {
                                    onDismiss()
                                    onOpenProfile(userId)
                                }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = display.username,
                                    color = tv.link,
                                    fontSize = (20 * uiScale).sp,
                                    lineHeight = (28 * uiScale).sp,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = if (banned) TextDecoration.LineThrough else null,
                                    modifier = Modifier.clickable {
                                        onDismiss()
                                        onOpenProfile(userId)
                                    }
                                )
                                if (display.userTitle.isNotBlank()) {
                                    Text(
                                        text = display.userTitle,
                                        color = tv.text,
                                        fontSize = (14 * uiScale).sp,
                                        lineHeight = (20 * uiScale).sp
                                    )
                                }
                                if (display.banners.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    UserBadges(display)
                                }
                                if (banned) {
                                    Text(
                                        text = "Tài khoản đã bị ban",
                                        color = if (tv.isDark) androidx.compose.ui.graphics.Color(0xFFF2B8B5) else androidx.compose.ui.graphics.Color(0xFFB3261E),
                                        fontSize = (12 * uiScale).sp,
                                        lineHeight = (18 * uiScale).sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (display.registerDate > 0) {
                                    Text(
                                        text = "Tham gia: ${Fmt.shortDate(display.registerDate)}",
                                        color = tv.dimmed,
                                        fontSize = (13 * uiScale).sp,
                                        lineHeight = (19 * uiScale).sp
                                    )
                                }
                                val lastActivity = display.raw?.long("last_activity") ?: 0L
                                if (lastActivity > 0) {
                                    Text(
                                        text = "Hoạt động: ${Fmt.timeAgo(lastActivity, settings.fullNumbers != "off")}",
                                        color = tv.dimmed,
                                        fontSize = (13 * uiScale).sp,
                                        lineHeight = (19 * uiScale).sp
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            MemberStat("Bài viết", Fmt.groupedVi(display.messageCount), uiScale)
                            MemberStat("Điểm cảm xúc", Fmt.groupedVi(display.reactionScore), uiScale)
                            MemberStat("Điểm", Fmt.groupedVi(display.raw?.int("trophy_points") ?: 0), uiScale)
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Hồ sơ",
                                color = tv.link,
                                fontSize = (14 * uiScale).sp,
                                modifier = Modifier.clickable {
                                    onDismiss()
                                    onOpenProfile(userId)
                                }
                            )
                            Spacer(Modifier.weight(1f))
                            if (display.canConverse) {
                                TvButton(
                                    text = "Gửi tin nhắn",
                                    onClick = { showCompose = true },
                                    small = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCompose && display != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) showCompose = false },
            title = { Text("Gửi tin nhắn cho ${display.username}") },
            text = {
                Column {
                    TvTextField(
                        value = dmTitle,
                        onValueChange = { dmTitle = it },
                        label = "Tiêu đề",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TvTextField(
                        value = dmText,
                        onValueChange = { dmText = it },
                        label = "Nội dung",
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 100.dp
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (dmTitle.isBlank() || dmText.isBlank() || busy) return@TextButton
                        scope.launch {
                            busy = true
                            try {
                                val res = graph.api.createConversation(listOf(userId), dmTitle.trim(), dmText)
                                val convId = conversationIdFrom(res)
                                showCompose = false
                                dmTitle = ""
                                dmText = ""
                                onDismiss()
                                toast(context, "Đã gửi tin nhắn.")
                                if (convId != null && convId > 0L) {
                                    onOpenConversation(convId)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                toast(context, e.message ?: "Không gửi được tin nhắn.")
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy
                ) { Text("Gửi") }
            },
            dismissButton = {
                TextButton(onClick = { if (!busy) showCompose = false }) { Text("Huỷ") }
            }
        )
    }
}

@Composable
private fun MemberStat(label: String, value: String, uiScale: Float) {
    val tv = tvColors()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = tv.dimmed,
            fontSize = (14 * uiScale).sp,
            lineHeight = (20 * uiScale).sp
        )
        Text(
            text = value,
            color = tv.text,
            fontSize = (18 * uiScale).sp,
            lineHeight = (26 * uiScale).sp,
            fontWeight = FontWeight.Normal
        )
    }
}
