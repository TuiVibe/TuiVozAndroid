/** Lightweight settings selectors so composables only recompose when the value they read changes. */
package app.tuivoz.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import app.tuivoz.TuiVozApp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
private fun <T> selectSetting(selector: (AppSettings) -> T): T {
    val flow = remember { TuiVozApp.graph.settings.settings.map(selector).distinctUntilChanged() }
    return flow.collectAsState(initial = selector(TuiVozApp.graph.settings.settings.value)).value
}

@Composable
fun rememberFullNumbers(): String = selectSetting { it.fullNumbers }

@Composable
fun rememberProxyImages(): Boolean = selectSetting { it.proxyImages }

@Composable
fun rememberImageOptimize(): Boolean = selectSetting { it.imageOptimize }

@Composable
fun rememberPostScreenshot(): Boolean = selectSetting { it.postScreenshot }

@Composable
fun rememberImageDownload(): Boolean = selectSetting { it.imageDownload }

@Composable
fun rememberStaticAvatars(): Boolean = selectSetting { it.staticAvatars }

@Composable
fun rememberReactorNames(): Boolean = selectSetting { it.reactorNames }

@Composable
fun rememberEmbedPlayback(): String = selectSetting { it.embedPlayback }

@Composable
fun rememberInfiniteScroll(): String = selectSetting { it.infiniteScroll }

@Composable
fun rememberAnonHideReply(): Boolean = selectSetting { it.anonMode == "hide" && it.anonHideReply }

/** Resume is only active when auto mode is on, or hint is on while auto mode is off. */
fun AppSettings.resumeThreadEnabled(): Boolean =
    resumeThreadMode == "on" || (resumeThreadMode == "off" && resumeThreadHint)

@Composable
fun rememberResumeThreadEnabled(): Boolean = selectSetting { it.resumeThreadEnabled() }

@Composable
fun rememberDataSavingMode(): String = selectSetting { it.dataSaving }

@Composable
fun rememberBannedUsersMode(): String = selectSetting { it.bannedUsers }

@Composable
fun rememberTempCacheKey(): Int = selectSetting {
    if (it.tempCacheEnabled) (it.tempCacheDays shl 16) xor it.tempCacheMaxMb else 0
}
