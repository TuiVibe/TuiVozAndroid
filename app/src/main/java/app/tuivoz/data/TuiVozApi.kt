/** Complete JSON API v1 client for TuiVoz host. */
package app.tuivoz.data

import android.net.Uri
import app.tuivoz.cache.PageRamCache
import app.tuivoz.core.Fmt
import app.tuivoz.core.Prefs
import app.tuivoz.core.SecureSessionStore
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private val contentTypeNameStarRe = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
private val contentTypeNameQuotedRe = Regex("filename=\"([^\"]+)\"", RegexOption.IGNORE_CASE)

class ApiException(
    val code: String?,
    override val message: String,
    val status: Int,
    val details: JSONObject? = null
) : Exception(message)

data class DownloadedImage(val bytes: ByteArray, val contentType: String, val filename: String = "", val totalBytes: Long = 0L)

data class DownloadedFile(val bytes: ByteArray, val contentType: String, val filename: String = "")

class TuiVozApi(
    val prefs: Prefs,
    private val secure: SecureSessionStore,
    private val pageCache: PageRamCache? = null,
    private val client: OkHttpClient
) {

    val baseUrl: String get() = prefs.baseUrl

    var onSessionExpired: (() -> Unit)? = null

    @Volatile
    private var cachedToken: String? = null
    @Volatile
    private var tokenLoaded = false

    var token: String?
        get() {
            if (!tokenLoaded) {
                synchronized(this) {
                    if (!tokenLoaded) {
                        cachedToken = secure.getToken()
                        tokenLoaded = true
                    }
                }
            }
            return cachedToken
        }
        set(value) {
            synchronized(this) {
                cachedToken = value
                tokenLoaded = true
            }
            secure.setToken(value)
        }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun request(
        path: String,
        method: String = "GET",
        query: Map<String, Any?> = emptyMap(),
        body: JSONObject? = null,
        multipart: MultipartBody? = null,
        form: FormBody? = null,
        auth: Boolean = true,
        forum: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        val urlBuilder = (baseUrl.trimEnd('/') + path).toHttpUrlOrNull()?.newBuilder()
            ?: throw ApiException("bad_base_url", "API base URL không hợp lệ.", 0)
        for ((key, value) in query) appendQuery(urlBuilder, key, value)
        val url = urlBuilder.build()

        val builder = Request.Builder().url(url)
        builder.header("Accept", "application/json")
        builder.header("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.8")
        builder.header("User-Agent", BROWSER_UA)
        val requestToken = token?.takeIf { it.isNotBlank() }
        if (auth && requestToken != null) builder.header("Authorization", "Bearer $requestToken")
        // TuiVoz scrapes voz with these cookies; send them on every call, not only
        // the forum-proxy ones, so the HTML fallback can read and write.
        val forumCookie = prefs.forumCookie.trim()
        if (forumCookie.isNotEmpty()) {
            builder.header("X-Forum-Cookie", forumCookie)
            if (forum) builder.header("Cookie", forumCookie)
        }

        when {
            form != null -> builder.method(method, form)
            multipart != null -> builder.method(method, multipart)
            method == "GET" || method == "HEAD" -> builder.method(method, null)
            method == "DELETE" -> {
                if (body != null) builder.method("DELETE", body.toString().toRequestBody(jsonType))
                else builder.method("DELETE", null)
            }
            else -> {
                val payload = body ?: JSONObject()
                builder.method(method, payload.toString().toRequestBody(jsonType))
            }
        }

        val call = client.newCall(builder.build())
        val response: Response = try {
            suspendCancellableCoroutine<Response> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: java.io.IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                ApiException("network_error", e.message ?: "Không kết nối được máy chủ.", 0)
                            )
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (continuation.isActive) continuation.resume(response) else response.close()
                    }
                })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw if (e is ApiException) e else ApiException("network_error", e.message ?: "Không kết nối được máy chủ.", 0)
        }
        response.use { res ->
            val text = res.body.charStream().use { reader ->
                val maxChars = 16 * 1024 * 1024
                val out = StringBuilder(minOf(maxChars, 64 * 1024))
                val buffer = CharArray(8192)
                while (out.length < maxChars) {
                    val read = reader.read(buffer, 0, minOf(buffer.size, maxChars - out.length))
                    if (read <= 0) break
                    out.append(buffer, 0, read)
                }
                out.toString()
            }
            res.header("X-Voz-Session")?.takeIf { it.isNotBlank() }?.let { rotated ->
                token = rotated
            }
            val payload = try {
                if (text.isBlank()) JSONObject() else JSONObject(text)
            } catch (_: Exception) {
                if (!res.isSuccessful) {
                    throw ApiException("http_${res.code}", text.take(300).ifBlank { "HTTP ${res.code}" }, res.code)
                }
                throw ApiException("bad_response", "Máy chủ trả về JSON không hợp lệ.", res.code)
            }
            if (!res.isSuccessful || (payload.has("ok") && !payload.optBoolean("ok", true))) {
                val err = payload.obj("error")
                val firstError = payload.objList("errors").firstOrNull()
                val code = err?.str("code")?.takeIf { it.isNotBlank() }
                    ?: firstError?.str("code")?.takeIf { it.isNotBlank() }
                    ?: "http_${res.code}"
                val message = err?.str("message")?.takeIf { it.isNotBlank() }
                    ?: firstError?.str("message")?.takeIf { it.isNotBlank() }
                    ?: payload.str("error").takeIf { it.isNotBlank() }
                    ?: "HTTP ${res.code}"
                val status = err?.int("status")?.takeIf { it > 0 } ?: res.code
                // Scrape failures also answer 401 (scrape_login_required): that means a
                // missing forum cookie, not that the app session died.
                val scrapeOnly = code.startsWith("scrape_")
                if (auth && !requestToken.isNullOrBlank() && !scrapeOnly && (status == 401 || code == "account_expired")) {
                    onSessionExpired?.invoke()
                }
                throw ApiException(code, message, status, err?.obj("details"))
            }
            if (!payload.has("ok")) {
                payload
            } else {
                when (val data = payload.opt("data")) {
                    null, JSONObject.NULL -> JSONObject()
                    is JSONObject -> data
                    is JSONArray -> JSONObject().put("items", data)
                    else -> JSONObject().put("value", data)
                }
            }
        }
    }

    private fun appendQuery(builder: okhttp3.HttpUrl.Builder, key: String, value: Any?) {
        if (value == null || value == "") return
        when (value) {
            is Boolean -> builder.addQueryParameter(key, if (value) "1" else "0")
            is Iterable<*> -> value.forEach { appendQuery(builder, "$key[]", it) }
            is Array<*> -> value.forEach { appendQuery(builder, "$key[]", it) }
            else -> builder.addQueryParameter(key, value.toString())
        }
    }

    // ── Auth ───────────────────────────────────────────────────────────
    suspend fun config(): JSONObject = request("/api/v1/config", auth = false)
    suspend fun pkce(): JSONObject = request("/api/v1/auth/pkce", auth = false)
    suspend fun authorize(challenge: String, state: String, scope: String? = null): JSONObject =
        request("/api/v1/auth/authorize", query = mapOf("code_challenge" to challenge, "state" to state, "scope" to scope), auth = false)

    suspend fun exchange(code: String, verifier: String): JSONObject {
        // Keep existing session (accounts) when adding/re-authing an account.
        val data = request("/api/v1/auth/exchange", "POST", body = JSONObject().put("code", code).put("verifier", verifier), auth = true)
        data.str("token").takeIf { it.isNotBlank() }?.let { token = it }
        clearPageCache()
        return data
    }

    suspend fun authStatus(): JSONObject {
        val data = request("/api/v1/auth/status")
        data.str("token").takeIf { it.isNotBlank() }?.let { token = it }
        return data
    }

    suspend fun switchAccount(userId: Long): JSONObject {
        val data = request("/api/v1/auth/switch", "POST", body = JSONObject().put("user_id", userId))
        data.str("token").takeIf { it.isNotBlank() }?.let { token = it }
        clearPageCache()
        return data
    }

    suspend fun logout(userId: Long? = null): JSONObject {
        val body = JSONObject().apply { if (userId != null) put("user_id", userId) }
        val data = request("/api/v1/auth/logout", "POST", body = body)
        val newToken = data.str("token").takeIf { it.isNotBlank() }
        if (newToken != null) token = newToken else if (userId == null || data.optBoolean("loggedOut", false)) token = null
        clearPageCache()
        return data
    }

    // ── Catalogs / config ──────────────────────────────────────────────
    suspend fun me(): JSONObject = request("/api/v1/me")
    suspend fun nodes(): JSONObject = request("/api/v1/nodes")
    suspend fun stats(): JSONObject = request("/api/v1/stats")
    suspend fun reactions(): JSONObject = request("/api/v1/reactions")
    suspend fun smilies(): JSONObject = request("/api/v1/smilies")
    suspend fun warnings(): JSONObject = request("/api/v1/warnings")
    suspend fun appConfig(): JSONObject = request("/api/v1/app-config")

    // ── Forums / threads ───────────────────────────────────────────────
    suspend fun forum(id: Long): JSONObject = request("/api/v1/forums/$id")
    suspend fun forumThreads(id: Long, page: Int = 1, extra: Map<String, Any?> = emptyMap()): JSONObject =
        request("/api/v1/forums/$id/threads", query = mapOf("page" to page) + extra)

    suspend fun searchForum(id: Long): JSONObject = request("/api/v1/search-forums/$id")
    suspend fun searchForumThreads(id: Long, page: Int = 1): JSONObject =
        request("/api/v1/search-forums/$id/threads", query = mapOf("page" to page))

    suspend fun threads(page: Int = 1, order: String = "post_date"): JSONObject =
        request("/api/v1/threads", query = mapOf("page" to page, "order" to order))

    suspend fun createThread(nodeId: Long, title: String, message: String, prefixId: Int? = null, attachmentKey: String? = null): JSONObject =
        request(
            "/api/v1/threads", "POST",
            body = JSONObject().apply {
                put("node_id", nodeId)
                put("title", title)
                put("message", message)
                if (prefixId != null && prefixId > 0) put("prefix_id", prefixId)
                if (!attachmentKey.isNullOrBlank()) put("attachment_key", attachmentKey)
            }
        )

    suspend fun thread(id: Long, page: Int = 1, force: Boolean = false): JSONObject {
        val key = pageCacheKey(id, page)
        if (!force) pageCache?.getThread(key)?.let { return it }
        val cache = pageCache
        val version = cache?.version()
        val requestId = cache?.nextRequestId()
        val result = request("/api/v1/threads/$id", query = mapOf("page" to page))
        cache?.putThread(key, result, id, version, requestId)
        return result
    }

    suspend fun threadMeta(id: Long): JSONObject = request("/api/v1/threads/$id/meta")
    suspend fun threadPosts(id: Long, page: Int = 1, force: Boolean = false): JSONObject {
        val key = pageCacheKey(id, page)
        if (!force) pageCache?.getPosts(key)?.let { return it }
        val cache = pageCache
        val version = cache?.version()
        val requestId = cache?.nextRequestId()
        val result = request("/api/v1/threads/$id/posts", query = mapOf("page" to page))
        cache?.putPosts(key, result, id, version, requestId)
        return result
    }

    fun invalidateThreadCache(id: Long) {
        pageCache?.invalidateThread(id)
    }

    fun invalidatePostCache(id: Long) {
        pageCache?.invalidatePost(id)
    }

    fun clearPageCache() {
        pageCache?.clear()
    }

    private fun pageCacheKey(threadId: Long, page: Int): String =
        "${baseUrl.trimEnd('/')}|acct:${prefs.activeAccountId}|thread:$threadId|page:$page"

    suspend fun updateThread(id: Long, fields: JSONObject): JSONObject =
        request("/api/v1/threads/$id", "POST", body = fields).also { invalidateThreadCache(id) }

    suspend fun moveThread(id: Long, targetNodeId: Long, starterAlert: Boolean = false): JSONObject =
        request("/api/v1/threads/$id/move", "POST", body = JSONObject().put("target_node_id", targetNodeId).put("starter_alert", starterAlert))
            .also { invalidateThreadCache(id) }

    suspend fun deleteThread(id: Long, starterAlert: Boolean? = null, hardDelete: Boolean? = null): JSONObject {
        val query = LinkedHashMap<String, Any?>()
        if (starterAlert != null) query["starter_alert"] = starterAlert
        if (hardDelete != null) query["hard_delete"] = hardDelete
        return request("/api/v1/threads/$id", "DELETE", query = query).also { invalidateThreadCache(id) }
    }

    suspend fun markThreadRead(id: Long, date: Long): JSONObject =
        request("/api/v1/threads/$id/mark-read", "POST", body = JSONObject().put("date", date)).also {
            pageCache?.patchThread(id) { thread ->
                thread.put("is_unread", false)
                thread.put("visitor_read_date", date)
            }
        }

    suspend fun watchThread(id: Long, watch: Boolean): JSONObject =
        request("/api/v1/threads/$id/watch", "POST", body = JSONObject().put("state", if (watch) "watch" else "unwatch")).also {
            pageCache?.patchThread(id) { thread -> thread.put("is_watching", watch) }
        }

    // ── Posts ──────────────────────────────────────────────────────────
    suspend fun post(id: Long): JSONObject = request("/api/v1/posts/$id")
    suspend fun createPost(threadId: Long, message: String, attachmentKey: String? = null): JSONObject =
        request(
            "/api/v1/posts", "POST",
            body = JSONObject().apply {
                put("thread_id", threadId)
                put("message", message)
                if (!attachmentKey.isNullOrBlank()) put("attachment_key", attachmentKey)
            }
        ).also { invalidateThreadCache(threadId) }

    suspend fun editPost(id: Long, message: String, extra: JSONObject? = null): JSONObject {
        val body = JSONObject().put("message", message)
        if (extra != null) {
            val keys = extra.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                body.put(key, extra.get(key))
            }
        }
        return request("/api/v1/posts/$id", "POST", body = body).also { invalidatePostCache(id) }
    }

    suspend fun deletePost(id: Long, query: Map<String, Any?> = emptyMap()): JSONObject =
        request("/api/v1/posts/$id", "DELETE", query = query).also {
            pageCache?.invalidatePostThread(id, query["thread_id"]?.toString()?.toLongOrNull())
        }

    suspend fun react(postId: Long, reactionId: Int): JSONObject =
        request("/api/v1/posts/$postId/react", "POST", body = JSONObject().put("reaction_id", reactionId)).also { invalidatePostCache(postId) }

    suspend fun postReactions(postId: Long): JSONObject = request("/api/v1/posts/$postId/reactions")

    suspend fun bookmarkPost(postId: Long, bookmark: Boolean): JSONObject {
        val state = if (bookmark) "bookmark" else "unbookmark"
        val result = try {
            // Match TuiVoz web: /api/xf/voz/* proxies the upstream form endpoint verbatim.
            request(
                "/api/xf/voz/posts/$postId/bookmark",
                "POST",
                form = FormBody.Builder().add("state", state).build()
            )
        } catch (e: ApiException) {
            if (e.status != 404 && e.status != 405) throw e
            request(
                "/api/v1/posts/$postId/bookmark",
                "POST",
                body = JSONObject().put("state", state)
            )
        }
        invalidatePostCache(postId)
        return result
    }

    suspend fun reportPost(postId: Long, message: String): JSONObject =
        request("/api/v1/posts/$postId/report", "POST", body = JSONObject().put("message", message))

    suspend fun warnPost(postId: Long, warningDefinitionId: Long): JSONObject =
        request("/api/v1/posts/$postId/warn", "POST", body = JSONObject().put("warning_definition_id", warningDefinitionId))

    suspend fun bookmarks(page: Int = 1): JSONObject = try {
        // Match TuiVoz web (/api/xf/voz/*); v1 wrapper returns the same payload shape.
        request("/api/xf/voz/bookmarks", query = mapOf("page" to page))
    } catch (e: ApiException) {
        if (e.status != 404 && e.status != 405) throw e
        request("/api/v1/bookmarks", query = mapOf("page" to page))
    }
    suspend fun watched(page: Int = 1): JSONObject = request("/api/v1/watched", query = mapOf("page" to page))

    // ── Attachments ────────────────────────────────────────────────────
    suspend fun attachmentKey(context: Map<String, Long>, type: String = "post"): JSONObject {
        val ctx = JSONObject()
        context.forEach { (k, v) -> ctx.put(k, v) }
        return request("/api/v1/attachments/key", "POST", body = JSONObject().put("type", type).put("context", ctx))
    }

    suspend fun uploadAttachment(key: String, filename: String, mime: String, bytes: ByteArray): JSONObject {
        val part = bytes.toRequestBody(mime.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType())
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("key", key)
            .addFormDataPart("attachment", filename, part)
            .build()
        return request("/api/v1/attachments", "POST", multipart = multipart)
    }

    suspend fun attachment(id: Long): JSONObject = request("/api/v1/attachments/$id")
    suspend fun deleteAttachment(id: Long, key: String? = null): JSONObject =
        request("/api/v1/attachments/$id", "DELETE", query = if (key != null) mapOf("key" to key) else emptyMap())

    // ── Conversations / DM ─────────────────────────────────────────────
    suspend fun conversations(page: Int = 1, unread: Boolean? = null): JSONObject {
        val query = LinkedHashMap<String, Any?>()
        query["page"] = page
        if (unread != null) query["unread"] = unread
        return request("/api/v1/conversations", query = query)
    }

    suspend fun createConversation(recipientIds: List<Long>, title: String, message: String): JSONObject =
        request(
            "/api/v1/conversations", "POST",
            body = JSONObject().put("recipient_ids", JSONArray(recipientIds)).put("title", title).put("message", message)
        )

    suspend fun conversation(id: Long, page: Int = 1): JSONObject =
        request("/api/v1/conversations/$id", query = mapOf("page" to page))

    suspend fun leaveConversation(id: Long): JSONObject = request("/api/v1/conversations/$id", "DELETE")

    suspend fun conversationMessages(id: Long, page: Int = 1): JSONObject =
        request("/api/v1/conversations/$id/messages", query = mapOf("page" to page))

    suspend fun markConversationRead(id: Long, date: Long): JSONObject =
        request("/api/v1/conversations/$id/mark-read", "POST", body = JSONObject().put("date", date))

    suspend fun replyConversation(conversationId: Long, message: String): JSONObject =
        request("/api/v1/conversation-messages", "POST", body = JSONObject().put("conversation_id", conversationId).put("message", message))

    suspend fun conversationMessage(id: Long): JSONObject = request("/api/v1/conversation-messages/$id")

    suspend fun editConversationMessage(messageId: Long, message: String): JSONObject =
        request("/api/v1/conversation-messages/$messageId", "POST", body = JSONObject().put("message", message))

    // ── Alerts ─────────────────────────────────────────────────────────
    suspend fun alerts(page: Int = 1, unread: Boolean? = null): JSONObject {
        val query = LinkedHashMap<String, Any?>()
        query["page"] = page
        if (unread != null) query["unread"] = unread
        return request("/api/v1/alerts", query = query)
    }

    suspend fun alert(id: Long): JSONObject = request("/api/v1/alerts/$id")
    suspend fun markAlert(id: Long, read: Boolean = true): JSONObject =
        request("/api/v1/alerts/$id/mark", "POST", body = if (read) JSONObject().put("read", true) else JSONObject().put("unread", true))

    // ── Users / profile wall ───────────────────────────────────────────
    suspend fun findUser(username: String): JSONObject =
        request("/api/v1/users/find", query = mapOf("username" to username))

    suspend fun user(id: Long): JSONObject = request("/api/v1/users/$id")
    suspend fun profilePosts(userId: Long, page: Int = 1): JSONObject =
        request("/api/v1/users/$userId/profile-posts", query = mapOf("page" to page))

    suspend fun createProfilePost(userId: Long, message: String): JSONObject =
        request("/api/v1/users/$userId/profile-posts", "POST", body = JSONObject().put("message", message))

    suspend fun createProfilePostDirect(userId: Long, message: String): JSONObject =
        request("/api/v1/profile-posts", "POST", body = JSONObject().put("user_id", userId).put("message", message))

    suspend fun profilePost(id: Long, page: Int = 1): JSONObject =
        request("/api/v1/profile-posts/$id", query = mapOf("page" to page))

    suspend fun profilePostComments(id: Long, page: Int = 1): JSONObject =
        request("/api/v1/profile-posts/$id/comments", query = mapOf("page" to page))

    suspend fun createProfilePostComment(postId: Long, message: String): JSONObject =
        request("/api/v1/profile-posts/$postId/comments", "POST", body = JSONObject().put("message", message))

    suspend fun createProfilePostCommentDirect(postId: Long, message: String): JSONObject =
        request("/api/v1/profile-post-comments", "POST", body = JSONObject().put("profile_post_id", postId).put("message", message))

    suspend fun profilePostComment(id: Long): JSONObject = request("/api/v1/profile-post-comments/$id")

    // ── Search ─────────────────────────────────────────────────────────
    suspend fun search(body: JSONObject): JSONObject {
        val payload = JSONObject().put("search_type", "post").put("order", "date")
        val keys = body.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            payload.put(key, body.get(key))
        }
        return request("/api/v1/search", "POST", body = payload)
    }

    suspend fun searchMember(userId: Long, content: String? = "post"): JSONObject =
        request(
            "/api/v1/search/member", "POST",
            body = JSONObject().apply {
                put("user_id", userId)
                if (!content.isNullOrBlank()) put("content", content)
            }
        )

    suspend fun searchResults(searchId: Long, page: Int = 1): JSONObject =
        request("/api/v1/search/$searchId", query = mapOf("page" to page))

    suspend fun searchOlder(searchId: Long, before: Long? = null): JSONObject =
        request(
            "/api/v1/search/$searchId/older", "POST",
            body = JSONObject().apply {
                if (before != null) put("before", before)
            }
        )

    // ── Analytics / media ──────────────────────────────────────────────
    suspend fun signals(events: JSONArray): JSONObject =
        request("/api/v1/signals", "POST", body = JSONObject().put("events", events))

    suspend fun douyin(url: String): JSONObject = request("/api/v1/douyin", query = mapOf("url" to url))
    suspend fun oembed(site: String, key: String): JSONObject = request("/api/v1/oembed", query = mapOf("site" to site, "key" to key))
    suspend fun imgurAlbum(albumId: String): JSONObject = request("/api/v1/imgur/album/$albumId/images", auth = false)

    suspend fun imageDownload(original: String, limit: Int = 0): DownloadedImage = withContext(Dispatchers.IO) {
        val base = baseUrl.trimEnd('/')
        val attachmentId = Fmt.attachmentIdFromUrl(original)?.takeIf { !original.contains("data.voz.vn", ignoreCase = true) }
        var filename = ""
        val endpoint = if (attachmentId != null) {
            runCatching { attachment(attachmentId) }.getOrNull()?.let { payload ->
                val att = payload.obj("attachment") ?: payload
                filename = att.str("filename")
            }
            "$base/api/attachment-download".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("id", attachmentId.toString())?.build()
        } else {
            "$base/api/image-download".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("url", original)
                ?.apply { if (limit > 0) addQueryParameter("limit", limit.toString()) }
                ?.build()
        } ?: throw ApiException("bad_base_url", "API base URL không hợp lệ.", 0)
        val builder = Request.Builder()
            .url(endpoint)
            .header("Accept", "image/*")
            .header("User-Agent", BROWSER_UA)
        token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("network_error", e.message ?: "Không kết nối được máy chủ.", 0)
        }
        response.use { res ->
            val type = res.header("Content-Type").orEmpty()
            if (!res.isSuccessful || !type.startsWith("image/")) {
                throw ApiException("image_download_failed", "Không tải được ảnh.", res.code)
            }
            val bytes = res.body.byteStream().use { stream ->
                val maxBytes = 64L * 1024L * 1024L
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) throw ApiException("image_download_failed", "Ảnh quá lớn.", res.code)
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            val total = res.header("X-Image-Total")?.trim()?.toLongOrNull() ?: 0L
            DownloadedImage(bytes, type, filename, total)
        }
    }

    suspend fun attachmentDownload(attachmentId: Long, inline: Boolean = false): DownloadedFile = withContext(Dispatchers.IO) {
        val base = baseUrl.trimEnd('/')
        val endpoint = "$base/api/attachment-download".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("id", attachmentId.toString())
            ?.apply { if (inline) addQueryParameter("name", "x") }
            ?.build() ?: throw ApiException("bad_base_url", "API base URL không hợp lệ.", 0)
        val builder = Request.Builder()
            .url(endpoint)
            .header("Accept", "*/*")
            .header("User-Agent", BROWSER_UA)
        token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("network_error", e.message ?: "Không kết nối được máy chủ.", 0)
        }
        response.use { res ->
            res.header("X-Voz-Session")?.takeIf { it.isNotBlank() }?.let { rotated -> token = rotated }
            val type = res.header("Content-Type").orEmpty().substringBefore(';').trim()
            val bytes = res.body.byteStream().use { stream ->
                val maxBytes = 64L * 1024L * 1024L
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) throw ApiException("attachment_download_failed", "Tệp đính kèm quá lớn.", res.code)
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            if (!res.isSuccessful || bytes.isEmpty() || type.contains("json", ignoreCase = true)) {
                val raw = String(bytes, Charsets.UTF_8).take(400)
                val message = runCatching {
                    val obj = JSONObject(raw)
                    val err = obj.opt("error")
                    when (err) {
                        is JSONObject -> err.optString("message").takeIf { it.isNotBlank() }
                        is String -> err.takeIf { it.isNotBlank() }
                        else -> null
                    } ?: obj.optString("message").takeIf { it.isNotBlank() }
                }.getOrNull() ?: raw.take(200)
                throw ApiException(
                    "attachment_download_failed",
                    message.ifBlank { "Không tải được tệp đính kèm." },
                    res.code
                )
            }
            val name = contentTypeNameStarRe
                .find(res.header("Content-Disposition").orEmpty())
                ?.groupValues?.get(1)
                ?.let { runCatching { Uri.decode(it) }.getOrNull() }
                ?: contentTypeNameQuotedRe
                    .find(res.header("Content-Disposition").orEmpty())
                    ?.groupValues?.get(1)
                ?: ""
            DownloadedFile(bytes, type, name)
        }
    }

    suspend fun pikUpload(bytes: ByteArray, filename: String, hash: String, format: String): JSONObject {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "$hash.${if (format == "jpeg") "jpg" else format}", bytes.toRequestBody("image/$format".toMediaTypeOrNull()))
            .addFormDataPart("hash", hash)
            .addFormDataPart("format", format)
            .addFormDataPart("name", filename.take(120))
            .build()
        return request("/api/v1/pik/upload", "POST", multipart = multipart, auth = false)
    }

    // ── Forum proxy helpers ────────────────────────────────────────────
    suspend fun forumLoginUrl(): JSONObject = request("/api/v1/forum/login-url", auth = false)
    suspend fun forumSearchUrl(): JSONObject = request("/api/v1/forum/search-url", auth = false)

    suspend fun forumKeepAlive(): JSONObject = request("/api/v1/forum/keep-alive", "POST", forum = true)
    suspend fun forumSession(): JSONObject = request("/api/v1/forum/session", forum = true)

    suspend fun supportBeacon(device: String = "d"): JSONObject =
        request("/api/v1/support/beacon", "POST", body = JSONObject().put("device", device), auth = false, forum = true)

    suspend fun samTelemetry(): JSONObject = request("/api/v1/support/sam-telemetry", "POST", forum = true)

    companion object {
        const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
