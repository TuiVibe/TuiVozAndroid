/** Auto-hide top chrome on downward scroll, reveal on upward pull (mirrors web chromeAutoHide). */
package app.tuivoz.feature

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

data class ChromeAutoHideState(
    val hidden: Boolean,
    val connection: NestedScrollConnection
)

@Composable
fun rememberChromeAutoHide(enabled: Boolean, resetKey: Any?): ChromeAutoHideState {
    val density = LocalDensity.current
    val hideThreshold = with(density) { 8.dp.toPx() }
    val revealThreshold = with(density) { 60.dp.toPx() }
    var hidden by remember { mutableStateOf(false) }
    var hideAccum by remember { mutableFloatStateOf(0f) }
    var revealAccum by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled) {
        if (!enabled) {
            hidden = false
            hideAccum = 0f
            revealAccum = 0f
        }
    }
    LaunchedEffect(resetKey) {
        hidden = false
        hideAccum = 0f
        revealAccum = 0f
    }

    val connection = remember(enabled, hideThreshold, revealThreshold) {
        object : NestedScrollConnection {
            // Compose scroll deltas are pointer deltas: pulling the finger up (scrolling content
            // forward) gives negative y, pulling down gives positive y.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!enabled) return Offset.Zero
                // At the top of the list a downward pull is overscroll, so the child consumes
                // nothing; treat the leftover delta as a reveal gesture.
                val dy = if (consumed.y != 0f) consumed.y else if (hidden) available.y else 0f
                if (dy == 0f) return Offset.Zero
                if (hidden) {
                    if (dy > 0f) {
                        revealAccum += dy
                        hideAccum = 0f
                        if (revealAccum >= revealThreshold) {
                            hidden = false
                            revealAccum = 0f
                        }
                    } else {
                        revealAccum = 0f
                    }
                } else {
                    if (dy < 0f) {
                        hideAccum -= dy
                        revealAccum = 0f
                        if (hideAccum >= hideThreshold) {
                            hidden = true
                            hideAccum = 0f
                        }
                    } else {
                        hideAccum = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }
    return ChromeAutoHideState(hidden, connection)
}
