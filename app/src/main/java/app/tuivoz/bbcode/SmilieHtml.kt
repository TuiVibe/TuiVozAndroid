/** Inline smilie replacement matching TuiVoz web `lib/smilies.js`. */
package app.tuivoz.bbcode

import app.tuivoz.core.Smilie

object SmilieHtml {
    private val skipTags = setOf("a", "code", "pre", "script", "style")
    private val tagRe = Regex("</?[a-zA-Z][a-zA-Z0-9]*\\b[^>]*>")
    private val tagNameRe = Regex("^<\\s*(/?)\\s*([a-zA-Z0-9]+)")
    private val entityRe = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z][a-zA-Z0-9]{1,15});")

    private class Matcher(
        val pattern: Regex,
        val byCode: Map<String, Smilie>
    )

    @Volatile private var cachedMatcher: java.lang.ref.WeakReference<Matcher>? = null
    @Volatile private var cachedSource: java.lang.ref.WeakReference<List<Smilie>>? = null

    fun reset() {
        cachedMatcher = null
        cachedSource = null
    }

    private fun matcher(smilies: List<Smilie>): Matcher? {
        if (smilies.isEmpty()) return null
        val existing = cachedMatcher?.get()
        if (existing != null && cachedSource?.get() === smilies) return existing
        val entries = ArrayList<Pair<String, Smilie>>()
        val byCode = HashMap<String, Smilie>()
        for (smilie in smilies) {
            if (!smilie.imageUrl.startsWith("https://data.voz.vn/")) continue
            for (code in smilie.codes) {
                if (code.isBlank()) continue
                byCode[code] = smilie
                entries.add(code to smilie)
            }
        }
        if (entries.isEmpty()) return null
        entries.sortByDescending { it.first.length }
        val pattern = Regex(entries.joinToString("|") { Regex.escape(it.first) })
        return Matcher(pattern, byCode).also {
            cachedMatcher = java.lang.ref.WeakReference(it)
            cachedSource = java.lang.ref.WeakReference(smilies)
        }
    }

    fun inject(html: String, smilies: List<Smilie>): String {
        if (html.isBlank() || smilies.isEmpty()) return html
        val matcher = matcher(smilies) ?: return html
        val out = StringBuilder(html.length + 128)
        var pos = 0
        var skipDepth = 0
        for (tagMatch in tagRe.findAll(html)) {
            if (tagMatch.range.first > pos) {
                out.append(transformText(html.substring(pos, tagMatch.range.first), matcher, skipDepth > 0))
            }
            val tag = tagMatch.value
            out.append(tag)
            val parsed = tagNameRe.find(tag.lowercase())
            if (parsed != null) {
                val closing = parsed.groupValues[1].isNotEmpty()
                val name = parsed.groupValues[2]
                if (name in skipTags) {
                    if (closing) {
                        if (skipDepth > 0) skipDepth--
                    } else if (!tag.trimEnd().endsWith("/>")) {
                        skipDepth++
                    }
                }
            }
            pos = tagMatch.range.last + 1
        }
        if (pos < html.length) out.append(transformText(html.substring(pos), matcher, skipDepth > 0))
        return out.toString()
    }

    private class Decoded(val text: String, val rawStarts: IntArray, val rawEnds: IntArray)

    private fun decodeEntity(name: String): String? {
        if (name.startsWith("#x", ignoreCase = true)) {
            val cp = name.substring(2).toIntOrNull(16) ?: return null
            return codePoint(cp)
        }
        if (name.startsWith("#")) {
            val cp = name.substring(1).toIntOrNull() ?: return null
            return codePoint(cp)
        }
        return when (name.lowercase()) {
            "lt" -> "<"
            "gt" -> ">"
            "amp" -> "&"
            "quot" -> "\""
            "apos" -> "'"
            "nbsp" -> "\u00A0"
            else -> null
        }
    }

    private fun codePoint(cp: Int): String? =
        if (Character.isValidCodePoint(cp) && cp != 0) String(Character.toChars(cp)) else null

    private fun decode(raw: String): Decoded {
        val chars = StringBuilder(raw.length)
        val starts = IntArray(raw.length)
        val ends = IntArray(raw.length)
        var count = 0
        var i = 0
        while (i < raw.length) {
            val start = i
            val entity = if (raw[i] == '&') entityRe.find(raw, i)?.takeIf { it.range.first == i } else null
            val decodedChar = entity?.let { decodeEntity(it.groupValues[1]) }
            if (entity != null && decodedChar != null) {
                val end = entity.range.last + 1
                for (ch in decodedChar) {
                    chars.append(ch)
                    if (count < starts.size) {
                        starts[count] = start
                        ends[count] = end
                    }
                    count++
                }
                i = end
            } else {
                chars.append(raw[i])
                if (count < starts.size) {
                    starts[count] = start
                    ends[count] = start + 1
                }
                count++
                i++
            }
        }
        return Decoded(chars.toString(), starts, ends)
    }

    private fun attrEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun isBoundarySpace(ch: Char): Boolean = ch.isWhitespace() || ch == '\u00A0'

    private fun transformText(raw: String, matcher: Matcher, skip: Boolean): String {
        if (skip || raw.isEmpty() || raw.isBlank()) return raw
        val decoded = decode(raw)
        val text = decoded.text
        val matches = matcher.pattern.findAll(text).toList()
        if (matches.isEmpty()) return raw
        val out = StringBuilder(raw.length + 128)
        var lastRaw = 0
        var replaced = false
        for (match in matches) {
            val code = match.value
            val smilie = matcher.byCode[code] ?: continue
            val start = match.range.first
            val end = match.range.last + 1
            if (!code.startsWith(":") || !code.endsWith(":")) {
                if (start > 0 && !isBoundarySpace(text[start - 1])) continue
                if (end < text.length) {
                    val next = text[end]
                    if (!isBoundarySpace(next) && next != '.' && next != ',' && next != '!' && next != '?') continue
                }
            }
            if (start >= decoded.text.length || end - 1 >= decoded.text.length) continue
            val rawStart = decoded.rawStarts[start]
            val rawEnd = decoded.rawEnds[end - 1]
            if (rawStart > lastRaw) out.append(raw, lastRaw, rawStart)
            val width = smilie.width.takeIf { it > 0 } ?: 24
            val height = smilie.height.takeIf { it > 0 } ?: 24
            val displayUrl = smilie.imageUrl2x.takeIf { it.startsWith("https://data.voz.vn/") } ?: smilie.imageUrl
            out.append("<img class=\"smilie\" src=\"").append(attrEscape(displayUrl)).append("#tv=")
                .append(width).append("x").append(height)
                .append("\" width=\"").append(width)
                .append("\" height=\"").append(height)
                .append("\" alt=\"").append(attrEscape(code))
                .append("\" />")
            lastRaw = rawEnd
            replaced = true
        }
        if (!replaced) return raw
        if (lastRaw < raw.length) out.append(raw, lastRaw, raw.length)
        return out.toString()
    }
}
