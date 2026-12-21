/** Filter model and matching engine (ports web filters/match.js). */
package app.tuivoz.filters

import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Post
import app.tuivoz.core.Thread
import app.tuivoz.core.arr
import app.tuivoz.core.bool
import app.tuivoz.core.jsonOf
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.core.strList
import app.tuivoz.settings.SettingsDefaults
import org.json.JSONArray
import org.json.JSONObject
import android.util.LruCache
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Locale
import java.util.TimeZone

data class FilterCondition(
    val field: String,
    val op: String,
    val mode: String,
    val or: Boolean,
    val value: String
)

data class UrlRule(val v: String, val m: String)

data class UserFilter(
    val id: String,
    val enabled: Boolean,
    val name: String,
    val scopes: List<String>,
    val action: String,
    val color: String,
    val join: String,
    val conditions: List<FilterCondition>,
    val customUrls: List<UrlRule>
)

data class FieldDef(val id: String, val label: String, val kind: String, val postOnly: Boolean = false, val threadOnly: Boolean = false)

object FilterDefs {
    val FIELD_DEFS = linkedMapOf(
        "username" to FieldDef("username", "Tên người đăng", "text"),
        "register_date" to FieldDef("register_date", "Ngày tham gia của người đăng", "date"),
        "reaction_score" to FieldDef("reaction_score", "Điểm tương tác của người đăng", "number"),
        "message_count" to FieldDef("message_count", "Số bài viết của người đăng", "number"),
        "react_ratio" to FieldDef("react_ratio", "% điểm tương tác / số bài viết", "number"),
        "post_text" to FieldDef("post_text", "Nội dung bài viết", "text", postOnly = true),
        "thread_title" to FieldDef("thread_title", "Tiêu đề chủ đề", "text", threadOnly = true),
        "thread_starter" to FieldDef("thread_starter", "Tên người tạo chủ đề", "text", threadOnly = true)
    )
    val FIELD_IDS = FIELD_DEFS.keys.toList()

    val TEXT_MODES = listOf("contains" to "Chứa", "wildcard" to "Wildcard", "regex" to "Regex")
    val OPERATORS = mapOf(
        "text" to listOf("eq" to "Khớp", "ne" to "Không khớp"),
        "number" to listOf("eq" to "=", "ne" to "≠", "lt" to "<", "lte" to "≤", "gt" to ">", "gte" to "≥"),
        "date" to listOf("lt" to "Trước ngày", "lte" to "Trước hoặc trong ngày", "gt" to "Sau ngày", "gte" to "Từ ngày")
    )
    val ACTIONS = linkedMapOf("hide" to "Ẩn", "delete" to "Xoá", "highlight" to "Nổi bật")
    val SCOPES = linkedMapOf("posts" to "Bài viết trong chủ đề", "threads" to "Danh sách chủ đề", "custom" to "Tự chọn")
    val URL_MODES = listOf("plain" to "Đường dẫn", "wildcard" to "Wildcard", "regex" to "Regex")
    val COLOR_PRESETS = listOf("#ff6600", "#e74c3c", "#f1c40f", "#2ecc71", "#3498db", "#9b59b6", "#e84393", "#95a5a6")

    fun fieldsForScope(scope: String): List<String> = when (scope) {
        "custom" -> FIELD_IDS
        "threads" -> FIELD_IDS.filter { FIELD_DEFS[it]?.threadOnly == true }
        else -> FIELD_IDS.filter { FIELD_DEFS[it]?.threadOnly != true }
    }

    fun conditionLabel(c: FilterCondition): String {
        val def = FIELD_DEFS[c.field] ?: return c.field
        val ops = OPERATORS[def.kind].orEmpty().toMap()
        if (def.kind == "text") {
            val mode = when (c.mode) {
                "regex" -> "regex"
                "wildcard" -> "wildcard"
                else -> "chứa"
            }
            return "${def.label} · ${ops[c.op] ?: c.op} ($mode) “${c.value.take(40)}”"
        }
        return "${def.label} ${ops[c.op] ?: c.op} ${c.value}"
    }

    fun filterSummary(filter: UserFilter): String {
        val parts = filter.conditions.mapIndexed { index, c ->
            val text = conditionLabel(c)
            when {
                index == 0 -> text
                filter.join == "custom" -> (if (c.or) "HOẶC " else "VÀ ") + text
                filter.join == "any" -> "HOẶC $text"
                else -> "VÀ $text"
            }
        }
        val action = ACTIONS[filter.action] ?: filter.action
        return parts.joinToString(" · ") + (if (parts.isNotEmpty()) " — " else "") + action
    }
}

object FilterEngine {
    private const val MAX_REGEX_CACHE = 256
    private val regexCache = Collections.synchronizedMap(HashMap<String, Regex?>())
    private val wildcardEscapeRe = Regex("[.+^\${}()|\\[\\]\\\\]")
    private val urlSchemeRe = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)
    private val hostPathRe = Regex("^(?:localhost|\\d{1,3}(?:\\.\\d{1,3}){3}|[\\w-]+\\.[\\w.-]+)(?::\\d+)?(/.*)$", RegexOption.IGNORE_CASE)
    private val literalRegexRe = Regex("^/(.*)/([a-z]*)$", RegexOption.IGNORE_CASE)
    private val hexColor6Re = Regex("^#[0-9a-f]{6}$", RegexOption.IGNORE_CASE)
    private val whitespaceRe = Regex("\\s+")
    private val plainPostTextCache = object : LruCache<Long, Pair<String, String>>(256) {}

    private fun plainPostText(post: Post): String {
        plainPostTextCache.get(post.postId)?.takeIf { it.first == post.message }?.let { return it.second }
        return BbCode.toPlain(post.message).also { plainPostTextCache.put(post.postId, post.message to it) }
    }

    private fun wildcardRegex(raw: String): Regex {
        val body = raw.replace(wildcardEscapeRe, "\\\\$0").replace("*", ".*").replace("?", ".")
        return Regex("^$body$", RegexOption.IGNORE_CASE)
    }

    fun normalizeUrlPattern(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return ""
        if (urlSchemeRe.containsMatchIn(s) || s.startsWith("//")) {
            return try {
                URI(if (s.startsWith("//")) "https:$s" else s).path?.ifBlank { s } ?: s
            } catch (_: Exception) {
                s
            }
        }
        val hostPath = hostPathRe.find(s)
        return hostPath?.groupValues?.get(1) ?: s
    }

    fun normalizeUrlRule(raw: JSONObject?): UrlRule? {
        if (raw == null) return null
        val v = normalizeUrlPattern(raw.str("v"))
        if (v.isEmpty()) return null
        val mode = raw.str("m").takeIf { it in listOf("plain", "wildcard", "regex") } ?: "plain"
        return UrlRule(v, mode)
    }

    private fun urlRegex(pattern: String): Regex? {
        val literal = literalRegexRe.find(pattern)
        return try {
            if (literal != null) {
                val flags = literal.groupValues[2]
                val opts = if (flags.contains("i") || flags.isEmpty()) setOf(RegexOption.IGNORE_CASE) else emptySet()
                Regex(literal.groupValues[1], opts)
            } else {
                Regex(pattern, RegexOption.IGNORE_CASE)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun customUrlMatches(patterns: List<UrlRule>, pathname: String): Boolean {
        if (pathname.isEmpty()) return false
        for (rule in patterns) {
            when (rule.m) {
                "wildcard" -> {
                    try {
                        if (wildcardRegex(rule.v).matches(pathname)) return true
                    } catch (_: Exception) {
                        // bad glob -> skip
                    }
                }
                "regex" -> {
                    val re = urlRegex(rule.v)
                    if (re != null && re.containsMatchIn(pathname)) return true
                }
                else -> if (pathname.contains(rule.v, ignoreCase = true)) return true
            }
        }
        return false
    }

    fun compilePattern(mode: String, value: String): Regex? {
        val key = "$mode:$value"
        if (regexCache.containsKey(key)) return regexCache[key]
        val raw = value.trim()
        var re: Regex? = null
        if (raw.isNotEmpty()) {
            try {
                re = when (mode) {
                    "wildcard" -> wildcardRegex(raw)
                    "regex" -> urlRegex(raw)
                    else -> null
                }
            } catch (_: Exception) {
                re = null
            }
        }
        if (regexCache.size >= MAX_REGEX_CACHE) regexCache.clear()
        regexCache[key] = re
        return re
    }

    fun patternError(mode: String, value: String): String {
        if (value.trim().isEmpty()) return "Chưa nhập giá trị."
        if (mode == "regex" || mode == "wildcard") {
            val raw = value.trim()
            val valid = if (mode == "wildcard") {
                try {
                    wildcardRegex(raw); true
                } catch (_: Exception) { false }
            } else compilePattern("regex", raw) != null
            if (!valid) return "Mẫu regex/wildcard không hợp lệ."
        }
        return ""
    }

    fun urlRuleError(rule: UrlRule): String {
        val v = rule.v.trim()
        if (v.isEmpty()) return "Chưa nhập URL."
        if (rule.m == "regex" && urlRegex(v) == null) return "Mẫu regex không hợp lệ."
        return ""
    }

    private fun matchText(mode: String, op: String, value: String, subject: String): Boolean {
        val matched = when (mode) {
            "wildcard", "regex" -> {
                val re = compilePattern(mode, value) ?: return false
                re.containsMatchIn(subject)
            }
            else -> subject.contains(value, ignoreCase = true)
        }
        return if (op == "ne") !matched else matched
    }

    private fun matchNumber(op: String, value: String, subject: Double?): Boolean {
        val target = value.toDoubleOrNull() ?: return false
        val actual = subject ?: return false
        if (actual.isNaN() || actual.isInfinite()) return false
        return when (op) {
            "eq" -> actual == target
            "ne" -> actual != target
            "lt" -> actual < target
            "lte" -> actual <= target
            "gt" -> actual > target
            "gte" -> actual >= target
            else -> false
        }
    }

    private fun matchDate(op: String, value: String, unixSeconds: Long?): Boolean {
        val actual = unixSeconds ?: return false
        if (actual == 0L) return false
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
        val date = try { fmt.parse(value.trim()) } catch (_: Exception) { null } ?: return false
        val start = date.time / 1000L
        val endOfDay = start + 86400L - 1L
        return when (op) {
            "lt" -> actual < start
            "lte" -> actual <= endOfDay
            "gt" -> actual > endOfDay
            "gte" -> actual >= start
            else -> false
        }
    }

    fun fieldValue(field: String, kind: String, thread: Thread?, post: Post?): Any? {
        val isPost = kind == "posts"
        val user = if (isPost) post?.user else thread?.user
        val starter = thread?.user
        return when (field) {
            "username" -> if (isPost) (user?.username ?: post?.username) else (user?.username ?: thread?.username)
            "register_date" -> user?.registerDate
            "reaction_score" -> user?.reactionScore?.toDouble()
            "message_count" -> user?.messageCount?.toDouble()
            "react_ratio" -> {
                val score = user?.reactionScore?.toDouble()
                val count = user?.messageCount?.toDouble()
                if (count != null && count > 0 && score != null) (score / count) * 100.0 else null
            }
            "post_text" -> post?.let(::plainPostText)
            "thread_title" -> thread?.title
            "thread_starter" -> starter?.username ?: thread?.username
            else -> null
        }
    }

    private fun conditionMatches(c: FilterCondition, kind: String, thread: Thread?, post: Post?): Boolean {
        val def = FilterDefs.FIELD_DEFS[c.field] ?: return false
        if (def.postOnly && kind != "posts") return false
        if (def.threadOnly && kind != "threads") return false
        val subject = fieldValue(c.field, kind, thread, post) ?: return false
        return when (def.kind) {
            "text" -> {
                if (c.value.trim().isEmpty()) false
                else matchText(c.mode.ifBlank { "contains" }, c.op.ifBlank { "eq" }, c.value, subject.toString())
            }
            "date" -> matchDate(c.op, c.value, (subject as? Number)?.toLong())
            else -> matchNumber(c.op, c.value, (subject as? Number)?.toDouble())
        }
    }

    fun filterMatches(filter: UserFilter, kind: String, thread: Thread?, post: Post?): Boolean {
        if (filter.conditions.isEmpty()) return false
        var result = conditionMatches(filter.conditions[0], kind, thread, post)
        for (i in 1 until filter.conditions.size) {
            val next = conditionMatches(filter.conditions[i], kind, thread, post)
            val useOr = when (filter.join) {
                "any" -> true
                "all" -> false
                else -> filter.conditions[i].or
            }
            result = if (useOr) result || next else result && next
        }
        return result
    }

    fun matchingFilter(filters: List<UserFilter>, kind: String, thread: Thread?, post: Post?, pathname: String): UserFilter? {
        for (filter in filters) {
            if (!filter.enabled) continue
            val inScope = filter.scopes.contains(kind) ||
                (filter.scopes.contains("custom") && customUrlMatches(filter.customUrls, pathname))
            if (!inScope) continue
            if (filterMatches(filter, kind, thread, post)) return filter
        }
        return null
    }

    fun normalizeFilter(raw: JSONObject?): UserFilter? {
        if (raw == null) return null
        val scopes = raw.strList("scopes").filter { it in FilterDefs.SCOPES }
        val action = raw.str("action").takeIf { it in FilterDefs.ACTIONS } ?: "hide"
        val join = raw.str("join").takeIf { it in listOf("all", "any", "custom") } ?: "all"
        val conditions = raw.objList("conditions").mapNotNull { c ->
            val field = c.str("field")
            val def = FilterDefs.FIELD_DEFS[field] ?: return@mapNotNull null
            val ops = FilterDefs.OPERATORS[def.kind].orEmpty().map { it.first }
            val op = c.str("op").takeIf { it in ops } ?: ops.firstOrNull() ?: "eq"
            val modes = listOf("contains", "wildcard", "regex")
            val mode = if (def.kind == "text" && c.str("mode") in modes) c.str("mode") else "contains"
            FilterCondition(field, op, mode, c.bool("or"), c.str("value").take(500))
        }.take(20)
        val color = raw.str("color").takeIf { hexColor6Re.matches(it) } ?: "#ff6600"
        val name = raw.str("name").replace(whitespaceRe, " ").trim().take(80)
        val urls = raw.arr("customUrls").let { arr ->
            val out = ArrayList<UrlRule>()
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val rule = normalizeUrlRule(arr.optJSONObject(i)) ?: continue
                val key = "${rule.m}:${rule.v}"
                if (seen.add(key)) out.add(rule)
                if (out.size >= 50) break
            }
            out
        }
        return UserFilter(
            id = raw.str("id").take(64).ifBlank { SettingsDefaults.makeId("f") },
            enabled = !raw.has("enabled") || raw.bool("enabled"),
            name = name,
            scopes = scopes,
            action = action,
            color = color,
            join = join,
            conditions = conditions,
            customUrls = urls
        )
    }

    fun toJson(filter: UserFilter): JSONObject {
        val conds = JSONArray()
        filter.conditions.forEach { c ->
            conds.put(jsonOf("field" to c.field, "op" to c.op, "mode" to c.mode, "or" to c.or, "value" to c.value))
        }
        val urls = JSONArray()
        filter.customUrls.forEach { u -> urls.put(jsonOf("v" to u.v, "m" to u.m)) }
        return jsonOf(
            "id" to filter.id,
            "enabled" to filter.enabled,
            "name" to filter.name,
            "scopes" to JSONArray(filter.scopes),
            "action" to filter.action,
            "color" to filter.color,
            "join" to filter.join,
            "conditions" to conds,
            "customUrls" to urls
        )
    }

    fun parseFilters(array: JSONArray?, max: Int = 200): List<UserFilter> {
        if (array == null) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<UserFilter>()
        for (i in 0 until array.length()) {
            val f = normalizeFilter(array.optJSONObject(i)) ?: continue
            if (seen.add(f.id)) out.add(f)
            if (out.size >= max) break
        }
        return out
    }

    fun filtersToJsonArray(filters: List<UserFilter>): JSONArray {
        val array = JSONArray()
        filters.forEach { array.put(toJson(it)) }
        return array
    }

    fun newCondition(scope: String = "posts"): FilterCondition =
        FilterCondition(FilterDefs.fieldsForScope(scope).firstOrNull() ?: "username", "eq", "contains", false, "")
}
