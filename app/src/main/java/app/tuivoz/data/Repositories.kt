/** Auth flow + session state repositories. */
package app.tuivoz.data

import app.tuivoz.core.Prefs
import app.tuivoz.core.SecureSessionStore
import app.tuivoz.core.User
import app.tuivoz.core.bool
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

data class SessionState(
    val loaded: Boolean = false,
    val loggedIn: Boolean = false,
    val me: User? = null,
    val accounts: List<User> = emptyList(),
    val unreadAlerts: Int = 0,
    val unreadConversations: Int = 0,
    val error: String? = null
)

class AppState(
    private val api: TuiVozApi,
    private val secure: SecureSessionStore
) {
    private val _session = MutableStateFlow(SessionState())
    val session: StateFlow<SessionState> = _session

    val isLoggedIn: Boolean get() = _session.value.loggedIn

    suspend fun refresh(silent: Boolean = false) {
        if (api.token.isNullOrBlank()) {
            _session.value = SessionState(loaded = true, loggedIn = false)
            return
        }
        try {
            val data = api.authStatus()
            val me = User.from(data.obj("me"))
            val accounts = User.parseList(data)
            val loggedIn = data.bool("loggedIn", me != null)
            _session.value = _session.value.copy(
                loaded = true,
                loggedIn = loggedIn && me != null,
                me = me,
                accounts = accounts,
                error = null
            )
            if (_session.value.loggedIn) refreshUnread()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val current = _session.value
            if (!silent || !current.loaded) {
                _session.value = current.copy(loaded = true, error = e.message)
            }
        }
    }

    fun clearError() {
        val current = _session.value
        if (current.error != null) _session.value = current.copy(error = null)
    }

    suspend fun refreshUnread() {
        if (!_session.value.loggedIn) return
        var alerts = _session.value.unreadAlerts
        var conversations = _session.value.unreadConversations
        try {
            val a = api.alerts(1, true)
            alerts = a.obj("pagination")?.int("total") ?: a.objList("alerts").size
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        try {
            val c = api.conversations(1, true)
            conversations = c.obj("pagination")?.int("total") ?: c.objList("conversations").size
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        _session.value = _session.value.copy(unreadAlerts = alerts, unreadConversations = conversations)
    }

    suspend fun switchAccount(userId: Long) {
        val data = api.switchAccount(userId)
        val me = User.from(data.obj("me"))
        val accounts = User.parseList(data)
        _session.value = _session.value.copy(loggedIn = me != null, me = me, accounts = accounts)
        refreshUnread()
    }

    suspend fun logout(userId: Long? = null) {
        try { api.logout(userId) } catch (_: Exception) { }
        if (userId == null || api.token.isNullOrBlank()) {
            secure.setToken(null)
            _session.value = SessionState(loaded = true, loggedIn = false)
        } else {
            refresh()
        }
    }

    fun setFromAuthData(data: JSONObject) {
        val me = User.from(data.obj("me"))
        val accounts = User.parseList(data)
        _session.value = SessionState(loaded = true, loggedIn = me != null, me = me, accounts = accounts)
    }
}

class AuthRepository(
    private val api: TuiVozApi,
    private val prefs: Prefs,
    private val appState: AppState
) {
    private val verifierKey = "oauth_verifier"
    private val stateKey = "oauth_state"
    private val challengeKey = "oauth_challenge"

    suspend fun startLogin(scope: String? = null): String {
        val pkce = api.pkce()
        val verifier = pkce.str("verifier")
        val challenge = pkce.str("challenge")
        val state = pkce.str("state")
        prefs.putString(verifierKey, verifier)
        prefs.putString(stateKey, state)
        prefs.putString(challengeKey, challenge)
        val auth = api.authorize(challenge, state, scope)
        return auth.str("url").ifBlank { auth.str("directUrl") }
    }

    fun oauthChallenge(): String = prefs.getString(challengeKey)

    suspend fun completeLogin(code: String, state: String): String? {
        val expected = prefs.getString(stateKey)
        val verifier = prefs.getString(verifierKey)
        if (state.isNotBlank() && expected.isNotBlank() && state != expected) return "State OAuth không khớp."
        if (verifier.isBlank()) return "Thiếu PKCE verifier — hãy bắt đầu đăng nhập lại."
        return try {
            val data = api.exchange(code, verifier)
            prefs.putString(verifierKey, "")
            prefs.putString(stateKey, "")
            prefs.putString(challengeKey, "")
            appState.setFromAuthData(data)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Đăng nhập thất bại."
        }
    }
}
