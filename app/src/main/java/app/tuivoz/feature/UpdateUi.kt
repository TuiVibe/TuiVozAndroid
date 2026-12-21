/** Update prompt overlay and Settings > Ứng dụng update controls. */
package app.tuivoz.feature

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.BuildConfig
import app.tuivoz.core.AppGraph
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import app.tuivoz.update.UpdateDownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val UPDATE_SLIDER_TICKS = SettingsDefaults.UPDATE_CHECK_INTERVALS

@Composable
fun UpdateBadgeOverlay(graph: AppGraph, topPadding: Dp) {
    val tv = tvColors()
    val info by graph.updater.available.collectAsState()
    val state by graph.updater.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding, start = 12.dp, end = 12.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = info != null,
            enter = slideInVertically(animationSpec = tween(220), initialOffsetY = { -it }) +
                fadeIn(animationSpec = tween(180)),
            exit = slideOutVertically(animationSpec = tween(180), targetOffsetY = { -it }) +
                fadeOut(animationSpec = tween(140))
        ) {
            val update = info
            if (update != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .background(tv.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, tv.quoteBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    when (val s = state) {
                        is UpdateDownloadState.Idle, is UpdateDownloadState.Error -> {
                            Text(
                                "Có cập nhật TuiVoz mới",
                                color = tv.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Phiên bản ${update.versionName} đã sẵn sàng.",
                                color = tv.dimmed,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            if (s is UpdateDownloadState.Error) {
                                Text(
                                    s.message,
                                    color = tv.dangerText,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvButton(
                                    text = if (s is UpdateDownloadState.Error) "Thử lại" else "Cập nhật",
                                    onClick = {
                                        scope.launch { graph.updater.downloadAndInstall(context) }
                                    },
                                    small = true
                                )
                                TvButton(
                                    text = "Không",
                                    onClick = { graph.updater.dismiss() },
                                    primary = false,
                                    small = true
                                )
                            }
                        }
                        is UpdateDownloadState.Downloading -> {
                            Text(
                                "Đang tải bản cập nhật ${update.versionName}",
                                color = tv.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            val progress = s.progress
                            if (progress != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .background(tv.border, RoundedCornerShape(2.dp))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                                            .height(4.dp)
                                            .background(tv.link, RoundedCornerShape(2.dp))
                                    )
                                }
                                Text(
                                    "${(progress * 100).roundToInt()}%",
                                    color = tv.dimmed,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            } else {
                                Text("Đang kết nối tới GitHub...", color = tv.dimmed, fontSize = 12.sp)
                            }
                        }
                        is UpdateDownloadState.Installing -> {
                            Text(
                                "Đang mở trình cài đặt",
                                color = tv.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Làm theo hướng dẫn của Android để hoàn tất cập nhật.",
                                color = tv.dimmed,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        is UpdateDownloadState.PermissionNeeded -> {
                            Text(
                                "Cần quyền cài đặt ứng dụng",
                                color = tv.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Hãy bật “Cho phép từ nguồn này” rồi quay lại TuiVoz để tiếp tục cập nhật.",
                                color = tv.dimmed,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvButton(
                                    text = "Mở cài đặt",
                                    onClick = { graph.updater.requestPermission(context) },
                                    small = true
                                )
                                TvButton(
                                    text = "Không",
                                    onClick = { graph.updater.dismiss() },
                                    primary = false,
                                    small = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateSettingsSection(graph: AppGraph) {
    val tv = tvColors()
    val settings by graph.settings.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    SectionTitle("Cập nhật TuiVoz")
    HintText("Tự động kiểm tra bản phát hành mới trên GitHub khi mở ứng dụng. Nếu có bản mới, TuiVoz sẽ hỏi bạn có muốn cập nhật hay không.")
    Text(
        "Phiên bản hiện tại: ${BuildConfig.VERSION_NAME}",
        color = tv.dimmed,
        fontSize = 12.sp,
        modifier = Modifier.padding(bottom = 8.dp)
    )
    SettingSwitch(
        label = "Tự động kiểm tra cập nhật",
        checked = settings.updateCheckEnabled,
        desc = "Tắt để không kiểm tra cập nhật khi mở ứng dụng."
    ) { graph.settings.setUpdateCheckEnabled(it) }
    if (settings.updateCheckEnabled) {
        Spacer(Modifier.height(4.dp))
        UpdateIntervalSlider(
            value = settings.updateCheckIntervalHours,
            onChange = { graph.settings.setUpdateCheckIntervalHours(it) }
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TvButton(
            text = if (checking) "Đang kiểm tra..." else "Kiểm tra cập nhật ngay",
            onClick = {
                if (!checking) {
                    scope.launch {
                        checking = true
                        message = null
                        try {
                            val info = graph.updater.checkNow()
                            message = if (info != null) {
                                "Có bản mới ${info.tag}."
                            } else {
                                "Bạn đang dùng phiên bản mới nhất."
                            }
                            message?.let { toast(context, it) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = e.message ?: "Không kiểm tra được cập nhật."
                            message?.let { toast(context, it) }
                        } finally {
                            checking = false
                        }
                    }
                }
            },
            enabled = !checking,
            small = true
        )
    }
    message?.let {
        Text(it, color = tv.dimmed, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun UpdateIntervalSlider(value: Int, onChange: (Int) -> Unit) {
    val tv = tvColors()
    val selectedIndex = UPDATE_SLIDER_TICKS.indexOf(value).takeIf { it >= 0 } ?: 2
    val lastIndex = UPDATE_SLIDER_TICKS.lastIndex
    var dragIndex by remember(value) { mutableStateOf<Int?>(null) }
    val shownIndex = dragIndex ?: selectedIndex
    val shownHours = UPDATE_SLIDER_TICKS.getOrElse(shownIndex) { value }
    val label = SettingsDefaults.UPDATE_CHECK_INTERVAL_LABELS[shownHours] ?: "${shownHours} giờ"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Thời gian giữa các lần kiểm tra",
                color = tv.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(label, color = tv.link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        val sliderState = rememberSliderState(
            value = selectedIndex.toFloat(),
            steps = (lastIndex - 1).coerceAtLeast(0),
            trackRange = 0f..lastIndex.toFloat()
        )
        LaunchedEffect(selectedIndex) {
            dragIndex = null
            if (sliderState.value != selectedIndex.toFloat()) sliderState.value = selectedIndex.toFloat()
        }
        Slider(
            state = sliderState,
            onValueChange = { raw ->
                val idx = raw.roundToInt().coerceIn(0, lastIndex)
                sliderState.value = idx.toFloat()
                dragIndex = idx
            },
            onValueChangeFinished = {
                val idx = dragIndex
                if (idx != null && idx != selectedIndex) onChange(UPDATE_SLIDER_TICKS[idx])
            },
            colors = SliderDefaults.colors(
                thumbColor = tv.link,
                activeTrackColor = tv.link,
                inactiveTrackColor = tv.border
            )
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            UPDATE_SLIDER_TICKS.forEach { hours ->
                Text(
                    SettingsDefaults.UPDATE_CHECK_INTERVAL_LABELS[hours] ?: "${hours}h",
                    color = if (hours == shownHours) tv.link else tv.dimmed,
                    fontSize = 10.sp
                )
            }
        }
    }
}