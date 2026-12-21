/** BBCode helpers copied from TuiVoz web. */
package app.tuivoz.bbcode

import app.tuivoz.core.Post
import java.net.URI
import kotlin.math.abs

private sealed interface SigNode
private data class SigText(val text: String) : SigNode
private data class SigTag(
    val tag: String,
    val arg: String,
    val attrs: String,
    val children: MutableList<SigNode> = mutableListOf()
) : SigNode

private val sigTagRe = Regex("\\[(/?)([a-z*]+)([^\\]]*)\\]", RegexOption.IGNORE_CASE)
private val sigAtomicTags = setOf("code", "icode", "php", "html", "plain")
private val sigHexRe = Regex("^#(?:[0-9a-f]{3}|[0-9a-f]{4}|[0-9a-f]{6}|[0-9a-f]{8})$", RegexOption.IGNORE_CASE)
private val sigNamedColors = mapOf(
    "red" to "#ff0000", "green" to "#008000", "blue" to "#0000ff", "orange" to "#ff8c00",
    "yellow" to "#ffff00", "purple" to "#800080", "pink" to "#ffc0cb", "brown" to "#a52a2a",
    "gray" to "#808080", "grey" to "#808080", "black" to "#000000", "white" to "#ffffff",
    "teal" to "#008080", "navy" to "#000080", "cyan" to "#00ffff"
)
private val sigSizes = mapOf(
    "1" to "9px", "2" to "10px", "3" to "12px", "4" to "15px",
    "5" to "18px", "6" to "22px", "7" to "26px"
)
private val sigBadUrlChars = Regex("[\\u0000-\\u0020\\[\\]\"<>]")
private val sigUrlSchemeRe = Regex("^https?://", RegexOption.IGNORE_CASE)
private val sigRgbFuncRe = Regex("^rgba?\\(([^)]*)\\)$", RegexOption.IGNORE_CASE)
private val sigRgbSplitRe = Regex("[,\\s/]+")
private val sigAlphaOnlyRe = Regex("^[a-zA-Z]+$")
private val sigPxSuffixRe = Regex("px$", RegexOption.IGNORE_CASE)
private val sigLeadingEqualsRe = Regex("^=\\s*")
private val sigDigitsRe = Regex("\\d+")
private val sigUsernameRe = Regex("^[A-Za-z0-9._-]+$")
private val sigQuoteAuthorSplitRe = Regex(",\\s*(?:post|member):", RegexOption.IGNORE_CASE)
private val sigImageSizeRe = Regex("(?:^|\\s)(?:size\\s*=|=\\s*)\\s*\"?(\\d+)(?:x(\\d+))?\"?", RegexOption.IGNORE_CASE)
private val sigWidthAttrRe = Regex("(?i)\\bwidth\\s*=\\s*\"?(\\d+)(?:px)?\"?", RegexOption.IGNORE_CASE)
private val sigHeightAttrRe = Regex("(?i)\\bheight\\s*=\\s*\"?(\\d+)(?:px)?\"?", RegexOption.IGNORE_CASE)
private val sigSizeAttrStripRe = Regex("\\s*(?:size|width|height)\\s*=\\s*\"[^\"]*\"", RegexOption.IGNORE_CASE)
private val sigSizeAttrLeadRe = Regex("^\\s*=\\s*([a-zA-Z]+)\\s*")
private val sigSizeAttrNumRe = Regex("=\\s*\\d+(?:x\\d+)?")
private val sigInlineAttachRe = Regex("\\[attach[^\\]]*\\]\\s*(\\d+)\\s*\\[/attach\\]", RegexOption.IGNORE_CASE)
private val sigBlankLinesRe = Regex("\\n{3,}")
private val sigKeyDouyinRe = Regex("^\\d{6,25}$")
private val sigKeyFacebookRe = Regex("^\\d+$")
private val sigKeyDailymotionRe = Regex("^[\\w-]+$")
private val sigKeyFlickrRe = Regex("^[\\w-]{3,32}$")
private val sigKeyYoutubeRe = Regex("^[\\w-]{11}$")
private val sigKeyRedditRe = Regex("^\\w+/comments/[a-z0-9]+(?:/[\\w-]*)?/?$", RegexOption.IGNORE_CASE)
private val sigKeyImgurRe = Regex("^[\\w-]{5,12}$")
private val sigAtomicCloseCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
private fun sigAtomicCloseRe(tag: String): Regex =
    sigAtomicCloseCache.getOrPut(tag) { Regex("\\[/${Regex.escape(tag)}\\]", RegexOption.IGNORE_CASE) }

private fun sigEscape(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private fun sigSafeUrl(value: String): String? {
    val raw = value.trim()
    if (!sigUrlSchemeRe.containsMatchIn(raw)) return null
    if (sigBadUrlChars.containsMatchIn(raw)) return null
    return try {
        val uri = URI(raw)
        if (uri.scheme != "http" && uri.scheme != "https") return null
        if (uri.userInfo != null) return null
        raw
    } catch (_: Exception) {
        null
    }
}

internal fun sigSafeColor(value: String): String? {
    val raw = value.trim()
    if (raw.isEmpty()) return null
    if (raw.startsWith("#")) {
        if (!sigHexRe.matches(raw)) return null
        val hex = raw.substring(1).lowercase()
        return when (hex.length) {
            3 -> "#${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            4 -> "#${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            6 -> "#$hex"
            8 -> "#${hex.substring(0, 6)}"
            else -> null
        }
    }
    val rgb = sigRgbFuncRe.matchEntire(raw)
    if (rgb != null) {
        val parts = rgb.groupValues[1].split(sigRgbSplitRe).filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        fun channel(part: String): Int? {
            val value = part.trim()
            return if (value.endsWith("%")) {
                value.dropLast(1).toFloatOrNull()?.let { (it * 255f / 100f).toInt() }
            } else {
                value.toFloatOrNull()?.toInt()
            }?.coerceIn(0, 255)
        }
        val r = channel(parts[0]) ?: return null
        val g = channel(parts[1]) ?: return null
        val b = channel(parts[2]) ?: return null
        if (parts.size >= 4) {
            val part = parts[3].trim()
            val alpha = if (part.endsWith("%")) {
                part.dropLast(1).toFloatOrNull()?.let { (it * 255f / 100f).toInt() }
            } else {
                part.toFloatOrNull()?.let { (it * 255f).toInt() }
            }
            if ((alpha ?: 255) <= 0) return null
        }
        return String.format(java.util.Locale.US, "#%02x%02x%02x", r, g, b)
    }
    return sigNamedColors[raw.lowercase().takeIf { sigAlphaOnlyRe.matches(it) } ?: ""]
}

internal fun sigSafeSize(value: String): String? {
    val raw = value.trim().replace(sigPxSuffixRe, "")
    sigSizes[raw]?.let { return it }
    val px = raw.toDoubleOrNull() ?: return null
    return if (px >= 8.0 && px <= 40.0) "${px.toInt()}px" else null
}

private fun sigSafeFont(value: String): String? {
    val raw = value.trim().lowercase().replace("\"", "").replace("'", "")
    return when {
        raw.contains("be vietnam pro") -> "'Be Vietnam Pro', sans-serif"
        raw.contains("be vietnam") -> "'Be Vietnam', sans-serif"
        raw.contains("sf pro display") || raw.contains("sf-pro-display") -> "'SF Pro Display', sans-serif"
        raw.contains("segoe ui") -> "'Segoe UI', sans-serif"
        raw.contains("roboto") -> "Roboto, sans-serif"
        else -> null
    }
}

/** Public watch URL for [MEDIA=<site>]key[/MEDIA], mirroring web editorCodec.js preview. */
private fun mediaWatchUrl(site: String, key: String): String? {
    val rawSite = site.trim().lowercase()
    val k = key.trim()
    return when {
        rawSite == "douyin" ->
            if (sigKeyDouyinRe.matches(k)) "https://www.douyin.com/video/$k" else null
        rawSite == "facebook" ->
            if (sigKeyFacebookRe.matches(k)) "https://www.facebook.com/watch/?v=$k" else null
        rawSite == "dailymotion" ->
            if (sigKeyDailymotionRe.matches(k)) "https://www.dailymotion.com/video/$k" else null
        rawSite == "flickr" ->
            if (sigKeyFlickrRe.matches(k)) "https://flic.kr/p/$k" else null
        rawSite == "youtube" && sigKeyYoutubeRe.matches(k) -> "https://www.youtube.com/watch?v=$k"
        rawSite == "twitter" || rawSite == "x" ->
            if (sigKeyFacebookRe.matches(k)) "https://x.com/i/status/$k" else null
        rawSite == "tiktok" ->
            if (sigKeyFacebookRe.matches(k)) "https://www.tiktok.com/@_/video/$k" else null
        rawSite == "reddit" ->
            if (sigKeyRedditRe.matches(k)) "https://www.reddit.com/r/$k" else null
        rawSite == "imgur" ->
            if (sigKeyImgurRe.matches(k)) "https://imgur.com/$k" else null
        rawSite == "vimeo" ->
            if (sigKeyFacebookRe.matches(k)) "https://vimeo.com/$k" else null
        else -> sigSafeUrl(k)
    }
}

private fun parseSigNodes(source: String): List<SigNode> {
    val root = SigTag("root", "", "")
    val stack = mutableListOf(root)
    var offset = 0
    for (m in sigTagRe.findAll(source)) {
        val closing = m.groupValues[1].isNotEmpty()
        val tag = m.groupValues[2].lowercase()
        val rawAttrs = m.groupValues[3]
        val attrText = rawAttrs.trim()
        val validTag = attrText.isEmpty() || attrText == "/" || attrText.startsWith("=") || attrText.contains('=')
        // Text such as "[not a tag]" is not BBCode; keep it literal for renderers.
        if (!validTag) continue
        if (m.range.first > offset) {
            stack.last().children.add(SigText(source.substring(offset, m.range.first)))
        }
        offset = m.range.last + 1
        if (closing) {
            if (tag == "hr" || tag == "br") continue
            val index = stack.indexOfLast { it.tag == tag }
            if (index > 0) {
                while (stack.size > index) stack.removeAt(stack.lastIndex)
            }
            continue
        }
        if (tag == "*" && stack.last().tag == "*") stack.removeAt(stack.lastIndex)
        val trimmedArg = attrText.replace(sigLeadingEqualsRe, "")
        val arg = if (trimmedArg.length >= 2 &&
            ((trimmedArg.first() == '"' && trimmedArg.last() == '"') ||
                (trimmedArg.first() == '\'' && trimmedArg.last() == '\''))
        ) trimmedArg.substring(1, trimmedArg.length - 1) else trimmedArg
        val node = SigTag(tag, arg, rawAttrs)
        stack.last().children.add(node)
        if (tag == "hr" || tag == "br") continue
        if (tag in sigAtomicTags) {
            val close = sigAtomicCloseRe(tag).find(source, offset)
            if (close != null) {
                node.children.add(SigText(source.substring(offset, close.range.first)))
                offset = close.range.last + 1
                continue
            }
        }
        stack.add(node)
    }
    if (offset < source.length) stack.last().children.add(SigText(source.substring(offset)))
    return root.children
}

private fun renderSigNodes(nodes: List<SigNode>): String = buildString {
    for (node in nodes) {
        when (node) {
            is SigText -> append(sigEscape(node.text).replace("\n", "<br/>"))
            is SigTag -> append(renderSigTag(node))
        }
    }
}

private fun sigTextOf(nodes: List<SigNode>): String = buildString {
    for (node in nodes) {
        when (node) {
            is SigText -> append(node.text)
            is SigTag -> if (node.tag in sigAtomicTags) {
                node.children.forEach { child -> if (child is SigText) append(child.text) }
            } else {
                append(sigTextOf(node.children))
            }
        }
    }
}

private fun parseImageSize(attrs: String): Pair<Int?, Int?> {
    val size = sigImageSizeRe.find(attrs)
    val widthAttr = sigWidthAttrRe.find(attrs)
    val heightAttr = sigHeightAttrRe.find(attrs)
    val sizeW = size?.groupValues?.get(1)?.toIntOrNull()
    val sizeH = size?.groupValues?.get(2)?.toIntOrNull() ?: sizeW
    val w = widthAttr?.groupValues?.get(1)?.toIntOrNull() ?: sizeW
    val h = heightAttr?.groupValues?.get(1)?.toIntOrNull() ?: sizeH
    return w to h
}

private fun renderSigTag(node: SigTag): String {
    val tag = node.tag
    if (tag == "*") return "<li>${renderSigNodes(node.children)}</li>"
    if (tag in sigAtomicTags) {
        val raw = sigTextOf(node.children)
        return if (tag == "icode" || tag == "plain") "<code>${sigEscape(raw)}</code>"
        else "<pre>${sigEscape(raw)}</pre>"
    }
    val body = renderSigNodes(node.children)
    return when (tag) {
        "b" -> "<b>$body</b>"
        "i" -> "<i>$body</i>"
        "u" -> "<u>$body</u>"
        "s" -> "<s>$body</s>"
        "hr" -> "<hr/>"
        "br" -> "<br/>"
        "embed", "media" -> {
            val rawText = sigTextOf(node.children).trim()
            if (tag == "media" && node.arg.isNotBlank() && rawText.isNotBlank()) {
                "<div data-media-site-id=\"${sigEscape(node.arg.lowercase())}\" data-media-key=\"${sigEscape(rawText)}\"></div>"
            } else {
                val url = if (tag == "media") mediaWatchUrl(node.arg, rawText) else sigSafeUrl(rawText)
                if (url != null) "<a href=\"${sigEscape(url)}\">${sigEscape(url)}</a>" else body
            }
        }
        "left" -> "<div style=\"text-align:start\">$body</div>"
        "center" -> "<div style=\"text-align:center\">$body</div>"
        "right" -> "<div style=\"text-align:end\">$body</div>"
        "justify" -> "<div style=\"text-align:start\">$body</div>"
        "list" -> {
            val listTag = if (node.arg.trim() == "1") "ol" else "ul"
            "<$listTag>$body</$listTag>"
        }
        "table" -> "<table>$body</table>"
        "tr" -> "<tr>$body</tr>"
        "td", "th" -> "<${node.tag}>$body</${node.tag}>"
        "color" -> sigSafeColor(node.arg)?.let { "<font color=\"$it\">$body</font>" } ?: body
        "size" -> sigSafeSize(node.arg)?.let { "<span style=\"font-size:$it\">$body</span>" } ?: body
        "font" -> sigSafeFont(node.arg)?.let { "<span style=\"font-family:$it\">$body</span>" } ?: body
        "heading" -> {
            val level = (node.arg.trim().toIntOrNull()?.plus(1) ?: 3).coerceIn(1, 6)
            "<h$level>$body</h$level>"
        }
        "h1", "h2", "h3", "h4", "h5", "h6" -> "<$tag>$body</$tag>"
        "url" -> {
            val rawText = sigTextOf(node.children).trim()
            val href = sigSafeUrl(node.arg.ifBlank { rawText })
            if (href != null) {
                val label = if (node.arg.isNotBlank()) body else sigEscape(href)
                "<a href=\"${sigEscape(href)}\">$label</a>"
            } else body
        }
        "user" -> {
            val id = node.arg.trim()
            if (!sigUsernameRe.matches(id)) body
            else "<a href=\"${sigEscape("https://voz.vn/u/$id/")}\">$body</a>"
        }
        "img" -> {
            val srcText = sigTextOf(node.children).trim()
            val (w, h) = parseImageSize(node.attrs)
            val extra = buildString {
                if (w != null && w > 0) append(" data-bb-width=\"$w\"")
                if (h != null && h > 0) append(" data-bb-height=\"$h\"")
            }
            sigSafeUrl(srcText)?.let { "<img src=\"${sigEscape(it)}\"$extra />" } ?: ""
        }
        "attach" -> {
            val id = sigDigitsRe.find(sigTextOf(node.children).trim())?.value
            if (id == null) body else {
                val (w, h) = parseImageSize(node.attrs)
                val extra = buildString {
                    if (w != null && w > 0) append(" data-bb-width=\"$w\"")
                    if (h != null && h > 0) append(" data-bb-height=\"$h\"")
                }
                "<img src=\"https://voz.vn/attachments/$id/\" alt=\"Ảnh đính kèm\"$extra />"
            }
        }
        "ispoiler" -> "<span style=\"background-color:#888;color:#888\">$body</span>"
        "quote" -> {
            val name = node.arg
                .split(sigQuoteAuthorSplitRe)
                .firstOrNull()
                .orEmpty()
                .trim()
            if (name.isBlank()) "<blockquote>$body</blockquote>"
            else "<blockquote class=\"xfBb-quote\" data-name=\"${sigEscape(name)}\">$body</blockquote>"
        }
        "spoiler" -> {
            val title = node.arg.ifBlank { "Spoiler" }
            "<details class=\"post-spoiler\"><summary>${sigEscape(title)}</summary>$body</details>"
        }
        else -> sigEscape("[${node.tag}${node.attrs}]") + body + sigEscape("[/${node.tag}]")
    }
}

data class BbImageTag(
    val range: IntRange,
    val url: String,
    val width: Int?,
    val height: Int?,
    val raw: String
)

/** IMG or [ATTACH] media tag parsed for the visual editor. */
data class BbMediaTag(
    val range: IntRange,
    val kind: BbMediaKind,
    val url: String,
    val attachId: Long?,
    val width: Int?,
    val height: Int?,
    val attrs: String,
    val raw: String
)

enum class BbMediaKind { IMG, ATTACH }

object BbCode {
    private val quoteRe = Regex("\\[quote(?:=[^\\]]*)?\\][\\s\\S]*?\\[/quote\\]", RegexOption.IGNORE_CASE)
    private val tagRe = Regex("\\[/?[a-z*][^\\]]*\\]", RegexOption.IGNORE_CASE)
    private val quoteDepthRe = Regex("\\[(/?)quote(?:=[^\\]]*)?\\]", RegexOption.IGNORE_CASE)
    private val imageRe = Regex("\\[img([^\\]]*)\\]([\\s\\S]*?)\\[/img\\]", RegexOption.IGNORE_CASE)
    private val mediaRe = Regex("\\[(img|attach)([^\\]]*)\\]([\\s\\S]*?)\\[/\\1\\]", RegexOption.IGNORE_CASE)

    fun toPlain(bbcode: String?): String =
        bbcode.orEmpty()
            .replace(quoteRe, "")
            .replace(tagRe, "")
            .replace(sigBlankLinesRe, "\n\n")
            .trim()

    fun stripQuotes(bbcode: String?): String {
        val source = bbcode.orEmpty()
        var depth = 0
        var out = StringBuilder()
        var last = 0
        for (match in quoteDepthRe.findAll(source)) {
            if (depth == 0) out.append(source.substring(last, match.range.first))
            depth += if (match.groupValues[1].isNotEmpty()) -1 else 1
            if (depth < 0) depth = 0
            last = match.range.last + 1
        }
        if (depth == 0) out.append(source.substring(last))
        return out.toString().replace(sigBlankLinesRe, "\n\n").trim()
    }

    fun quoteBlock(post: Post): String {
        val author = post.username.replace("\"", "")
        val member = if (post.userId > 0) ", member: ${post.userId}" else ""
        val body = stripQuotes(post.message)
        return "[QUOTE=\"$author, post: ${post.postId}$member\"]\n$body\n[/QUOTE]"
    }

    fun attachmentBbcode(id: Long): String = "[ATTACH]$id[/ATTACH]"

    fun imageBbcode(url: String, size: Int? = null): String =
        if (size != null) "[IMG size=\"${size}x${size}\"]$url[/IMG]" else "[IMG]$url[/IMG]"

    fun imageBbcode(url: String, width: Int?, height: Int?): String {
        if (width == null || width <= 0) return "[IMG]$url[/IMG]"
        val w = width.coerceAtLeast(16)
        if (height != null && height > 0) {
            val h = height.coerceAtLeast(1)
            return if (abs(w - h) > 1) "[IMG size=\"${w}x${h}\"]$url[/IMG]" else "[IMG width=\"${w}px\"]$url[/IMG]"
        }
        return "[IMG width=\"${w}px\"]$url[/IMG]"
    }

    /** Strips size/width/height attrs and appends the resized spec, matching web `sizedAttrs`. */
    private fun sizedAttrs(rawAttrs: String, width: Int, height: Int?): String {
        val w = width.coerceAtLeast(16)
        val rest = rawAttrs
            .replace(sigSizeAttrStripRe, "")
            .replace(sigSizeAttrLeadRe) { match -> " type=\"${match.groupValues[1]}\" " }
            .replace(sigSizeAttrNumRe, "")
            .trim()
        val spec = if (height != null && height > 0 && abs(height - w) > 1) {
            "size=\"${w}x${height}\""
        } else {
            "width=\"${w}px\""
        }
        return " " + (if (rest.isNotEmpty()) "$rest " else "") + spec
    }

    /** Rewrites an IMG/ATTACH tag with a new size, preserving non-size attributes and attachment ids. */
    fun mediaBbcode(tag: BbMediaTag, width: Int, height: Int?): String {
        val attrs = sizedAttrs(tag.attrs, width, height)
        return when (tag.kind) {
            BbMediaKind.IMG -> "[IMG$attrs]${tag.url}[/IMG]"
            BbMediaKind.ATTACH -> "[ATTACH$attrs]${tag.attachId ?: 0L}[/ATTACH]"
        }
    }

    fun imageTags(bbcode: String?): List<BbImageTag> {
        val source = bbcode.orEmpty()
        return imageRe.findAll(source).mapNotNull { match ->
            val url = match.groupValues[2].trim()
            if (url.isEmpty()) return@mapNotNull null
            val (w, h) = parseImageSize(match.groupValues[1])
            BbImageTag(match.range, url, w, h, match.value)
        }.toList()
    }

    fun mediaTags(bbcode: String?): List<BbMediaTag> {
        val source = bbcode.orEmpty()
        return mediaRe.findAll(source).mapNotNull { match ->
            val rawKind = match.groupValues[1].lowercase()
            val attrs = match.groupValues[2]
            val inner = match.groupValues[3].trim()
            val (w, h) = parseImageSize(attrs)
            if (rawKind == "img") {
                if (inner.isEmpty()) return@mapNotNull null
                BbMediaTag(match.range, BbMediaKind.IMG, inner, null, w, h, attrs, match.value)
            } else {
                val id = sigDigitsRe.find(inner)?.value?.toLongOrNull() ?: return@mapNotNull null
                BbMediaTag(
                    match.range,
                    BbMediaKind.ATTACH,
                    "https://voz.vn/attachments/$id/",
                    id,
                    w,
                    h,
                    attrs,
                    match.value
                )
            }
        }.toList()
    }

    fun inlineAttachIds(bbcode: String): Set<Long> =
        sigInlineAttachRe
            .findAll(bbcode)
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .toSet()

    fun stripQuoted(bbcode: String): String = stripQuotes(bbcode)

    fun signatureHtml(bbcode: String?): String {
        val source = bbcode.orEmpty().trim()
        if (source.isEmpty()) return ""
        return renderSigNodes(parseSigNodes(source))
    }

    fun fallbackHtml(bbcode: String): String = signatureHtml(bbcode)
}
