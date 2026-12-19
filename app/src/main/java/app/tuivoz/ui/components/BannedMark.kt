/** Banned-name strike hook matching TuiVoz web lib/bannedUsers.js. */
package app.tuivoz.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.tuivoz.TuiVozApp
import app.tuivoz.core.User

/**
 * Resolves whether [userId] is banned.
 * - `off`: never checks.
 * - `smart`: only when [onDemand] (opened member card or profile).
 * - `all`: bulk checks visible usernames, skipping accounts whose payload
 *   proves a visible profile ([User.mayBeBanned] false).
 */
@Composable
fun rememberBannedMark(userId: Long, user: User? = null, onDemand: Boolean = false): Boolean {
    val settings by TuiVozApp.graph.settings.settings.collectAsState()
    val mode = settings.bannedUsers
    val banned by produceState(
        initialValue = false,
        userId,
        mode,
        onDemand,
        user?.raw
    ) {
        value = when {
            mode == "off" || userId <= 0L -> false
            !onDemand && mode != "all" -> false
            !onDemand && user != null && user.canViewProfile != null && !user.mayBeBanned -> false
            else -> TuiVozApp.graph.banned.check(userId)
        }
    }
    return banned
}
