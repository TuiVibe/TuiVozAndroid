/** Auth flow + session state repositories. */
package app.tuivoz.data

import app.tuivoz.core.Prefs
import app.tuivoz.core.User
import app.tuivoz.core.WebProfileStore
import app.tuivoz.core.bool
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.webview.WebProfiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

data class SessionState(
    val loaded: Boolean = false,
    val loggedIn: Boolean = false,
    val me: User? = null,
    val accounts: List<User> = emptyList(),
    val unreadAlerts: Int = 0,
    val unreadConversations: Int = 0,
    val expired: Boolean = false,
    val error: String? = null
)

class AppState(
    private val api: TuiVozApi,
    private val prefs: Prefs,
    private val webProfiles: WebProfileStore,
    private val catalogs: CatalogRepository
) {
    private val _session = MutableStateFlow(SessionState())
    private val unreadRefreshLock = kotlinx.coroutines.sync.Mutex()
    val session: StateFlow<SessionState> = _session

    val isLoggedIn: Boolean get() = _session.value.loggedIn

    private fun applyActiveAccount(accountId: Long) {
        if (accountId > 0L) {
            prefs.activeAccountId = accountId
            prefs.forumCookie = webProfiles.forumCookie(accountId)
        }
        catalogs.invalidate()
    }

    suspend fun refresh(silent: Boolean = false) {
        if (api.token.isNullOrBlank()) {
            prefs.activeAccountId = 0L
            prefs.forumCookie = ""
            _session.value = SessionState(loaded = true, loggedIn = false)
            return
        }
        try {
            val data = api.authStatus()
            val me = User.from(data.obj("me"))
            val accounts = User.parseList(data)
            val loggedIn = me != null && data.bool("loggedIn", true)
            val expired = !loggedIn && accounts.isNotEmpty()
            if (loggedIn) {
                applyActiveAccount(me.userId)
            } else if (expired) {
                val saved = prefs.activeAccountId
                if (saved == 0L || accounts.none { it.userId == saved }) {
                    prefs.activeAccountId = accounts.first().userId
                }
                applyActiveAccount(prefs.activeAccountId)
            } else {
                prefs.activeAccountId = 0L
                prefs.forumCookie = ""
            }
            _session.value = _session.value.copy(
                loaded = true,
                loggedIn = loggedIn,
                me = if (loggedIn) me else null,
                accounts = accounts,
                expired = expired,
                error = if (expired) "Phiên đăng nhập đã hết hạn — cần đăng nhập lại." else null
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

    fun markExpired() {
        val current = _session.value
        if (current.expired) return
        _session.value = current.copy(
            loggedIn = false,
            me = null,
            expired = true,
            error = "Phiên đăng nhập đã hết hạn — cần đăng nhập lại."
        )
    }

    suspend fun refreshUnread() {
        if (!unreadRefreshLock.tryLock()) return
        try {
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
            if (_session.value.loggedIn) {
                _session.value = _session.value.copy(unreadAlerts = alerts, unreadConversations = conversations)
            }
        } finally {
            unreadRefreshLock.unlock()
        }
    }

    suspend fun switchAccount(userId: Long) {
        try {
            val data = api.switchAccount(userId)
            val me = User.from(data.obj("me"))
            val accounts = User.parseList(data)
            val activeId = me?.userId ?: userId
            applyActiveAccount(activeId)
            _session.value = _session.value.copy(
                loggedIn = me != null,
                me = me,
                accounts = accounts,
                expired = false,
                error = null
            )
            refreshUnread()
        } catch (e: ApiException) {
            if (e.code == "account_expired" || e.status == 401) {
                prefs.activeAccountId = userId
                _session.value = _session.value.copy(
                    loggedIn = false,
                    me = null,
                    expired = true,
                    error = "Phiên tài khoản đã hết hạn — cần đăng nhập lại."
                )
            }
            throw e
        }
    }

    suspend fun logout(userId: Long? = null) {
        try {
            api.logout(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { }
        catalogs.invalidate()
        if (userId == null) {
            api.token = null
            prefs.activeAccountId = 0L
            prefs.forumCookie = ""
            WebProfiles.clearAll()
            _session.value = SessionState(loaded = true, loggedIn = false)
        } else {
            WebProfiles.deleteAccount(userId)
            if (prefs.activeAccountId == userId) {
                prefs.activeAccountId = 0L
                prefs.forumCookie = ""
            }
            if (api.token.isNullOrBlank()) {
                api.token = null
                prefs.activeAccountId = 0L
                prefs.forumCookie = ""
                WebProfiles.clearAll()
                _session.value = SessionState(loaded = true, loggedIn = false)
            } else {
                refresh()
            }
        }
    }

    fun setFromAuthData(data: JSONObject) {
        val me = User.from(data.obj("me"))
        val accounts = User.parseList(data)
        if (me != null) applyActiveAccount(me.userId)
        _session.value = SessionState(
            loaded = true,
            loggedIn = me != null,
            me = me,
            accounts = accounts,
            expired = false
        )
    }
}

class AuthRepository(
    private val api: TuiVozApi,
    private val prefs: Prefs,
    private val appState: AppState,
    private val webProfiles: WebProfileStore
) {
    private val verifierKey = "oauth_verifier"
    private val stateKey = "oauth_state"

    suspend fun startLogin(scope: String? = null): String {
        val pkce = api.pkce()
        val verifier = pkce.str("verifier")
        val challenge = pkce.str("challenge")
        val state = pkce.str("state")
        if (verifier.isBlank() || challenge.isBlank() || state.isBlank()) {
            throw IllegalStateException("Máy chủ không trả về PKCE hợp lệ.")
        }
        prefs.putString(verifierKey, verifier)
        prefs.putString(stateKey, state)
        val auth = api.authorize(challenge, state, scope)
        return auth.str("url").ifBlank { auth.str("directUrl") }
    }

    suspend fun completeLogin(code: String, state: String): String? {
        val expected = prefs.getString(stateKey)
        val verifier = prefs.getString(verifierKey)
        if (expected.isNotBlank() && state != expected) return "State OAuth không khớp."
        if (verifier.isBlank()) return "Thiếu PKCE verifier — hãy bắt đầu đăng nhập lại."
        return try {
            // /api/oauth2/token is Cloudflare-blocked; the login WebView already holds the
            // forum session, so hand its cookies to the exchange for the scrape fallback.
            val pendingCookie = webProfiles.pendingProfile()?.let { WebProfileStore.forumCookieFrom(it.cookies) }.orEmpty()
            if (pendingCookie.isNotBlank()) prefs.forumCookie = pendingCookie
            val data = api.exchange(code, verifier)
            val userId = (data.obj("me")?.int("user_id") ?: 0).toLong()
            if (userId > 0) {
                webProfiles.commitPending(userId)
                prefs.activeAccountId = userId
                prefs.forumCookie = webProfiles.forumCookie(userId)
            }
            prefs.putString(verifierKey, "")
            prefs.putString(stateKey, "")
            appState.setFromAuthData(data)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Đăng nhập thất bại."
        }
    }
}
