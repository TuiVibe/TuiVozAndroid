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
private val sigHexRe = Regex("^#(?:[0-9a-f]{3}|[0-9a-f]{6})$", RegexOption.IGNORE_CASE)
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

private fun sigEscape(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private fun sigSafeUrl(value: String): String? {
    val raw = value.trim()
    if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(raw)) return null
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

private fun sigSafeColor(value: String): String? {
    val raw = value.trim()
    if (sigHexRe.matches(raw)) return raw.lowercase()
    return sigNamedColors[raw.lowercase()]
}

private fun sigSafeSize(value: String): String? {
    val raw = value.trim().replace(Regex("px$", RegexOption.IGNORE_CASE), "")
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

private fun parseSigNodes(source: String): List<SigNode> {
    val root = SigTag("root", "", "")
    val stack = mutableListOf(root)
    var offset = 0
    for (m in sigTagRe.findAll(source)) {
        if (m.range.first > offset) {
            stack.last().children.add(SigText(source.substring(offset, m.range.first)))
        }
        offset = m.range.last + 1
        val closing = m.groupValues[1].isNotEmpty()
        val tag = m.groupValues[2].lowercase()
        if (closing) {
            val index = stack.indexOfLast { it.tag == tag }
            if (index > 0) {
                while (stack.size > index) stack.removeAt(stack.lastIndex)
            } else {
                stack.last().children.add(SigText(m.value))
            }
            continue
        }
        if (tag == "*" && stack.last().tag == "*") stack.removeAt(stack.lastIndex)
        val rawAttrs = m.groupValues[3]
        val trimmedArg = rawAttrs.trim().replace(Regex("^=\\s*"), "")
        val arg = if (trimmedArg.length >= 2 &&
            ((trimmedArg.first() == '"' && trimmedArg.last() == '"') ||
                (trimmedArg.first() == '\'' && trimmedArg.last() == '\''))
        ) trimmedArg.substring(1, trimmedArg.length - 1) else trimmedArg
        val node = SigTag(tag, arg, rawAttrs)
        stack.last().children.add(node)
        if (tag == "hr") continue
        if (tag in sigAtomicTags) {
            val close = Regex("\\[/${Regex.escape(tag)}\\]", RegexOption.IGNORE_CASE).find(source, offset)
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

private fun renderSigTag(node: SigTag): String {
    val tag = node.tag
    if (tag == "*") return "<li>${renderSigNodes(node.children)}</li>"
    if (tag in sigAtomicTags) {
        val raw = node.children.joinToString("") { if (it is SigText) it.text else "" }
        return "<code>${sigEscape(raw)}</code>"
    }
    val body = renderSigNodes(node.children)
    return when (tag) {
        "b" -> "<b>$body</b>"
        "i" -> "<i>$body</i>"
        "u" -> "<u>$body</u>"
        "s" -> "<s>$body</s>"
        "hr" -> "<hr/>"
        "br" -> "<br/>"
        "left" -> "<div style=\"text-align:left\">$body</div>"
        "center" -> "<div style=\"text-align:center\">$body</div>"
        "right" -> "<div style=\"text-align:right\">$body</div>"
        "list" -> "<ul>$body</ul>"
        "color" -> sigSafeColor(node.arg)?.let { "<font color=\"$it\">$body</font>" } ?: body
        "size" -> sigSafeSize(node.arg)?.let { "<span style=\"font-size:$it\">$body</span>" } ?: body
        "font" -> sigSafeFont(node.arg)?.let { "<span style=\"font-family:$it\">$body</span>" } ?: body
        "url" -> {
            val rawText = node.children.joinToString("") { child ->
                when (child) {
                    is SigText -> child.text
                    is SigTag -> "[${child.tag}]"
                }
            }.trim()
            val href = sigSafeUrl(node.arg.ifBlank { rawText })
            if (href != null) {
                val label = if (node.arg.isNotBlank()) body else sigEscape(href)
                "<a href=\"${sigEscape(href)}\">$label</a>"
            } else body
        }
        "img" -> {
            val srcText = node.children.joinToString("") { if (it is SigText) it.text else "" }.trim()
            sigSafeUrl(srcText)?.let { "<img src=\"${sigEscape(it)}\" />" } ?: ""
        }
        "quote", "spoiler" -> body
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

object BbCode {
    private val quoteRe = Regex("\\[quote(?:=[^\\]]*)?\\][\\s\\S]*?\\[/quote\\]", RegexOption.IGNORE_CASE)
    private val tagRe = Regex("\\[/?[a-z*][^\\]]*\\]", RegexOption.IGNORE_CASE)
    private val quoteDepthRe = Regex("\\[(/?)quote(?:=[^\\]]*)?\\]", RegexOption.IGNORE_CASE)
    private val imageRe = Regex("\\[img([^\\]]*)\\]([\\s\\S]*?)\\[/img\\]", RegexOption.IGNORE_CASE)

    fun toPlain(bbcode: String?): String =
        bbcode.orEmpty()
            .replace(quoteRe, "")
            .replace(tagRe, "")
            .replace(Regex("\\n{3,}"), "\n\n")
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
        return out.toString().replace(Regex("\\n{3,}"), "\n\n").trim()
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

    private fun parseImageSize(attrs: String): Pair<Int?, Int?> {
        val size = Regex("(?:^|\\s)(?:size\\s*=|=\\s*)\\s*\"?(\\d+)(?:x(\\d+))?\"?", RegexOption.IGNORE_CASE).find(attrs)
        val widthAttr = Regex("(?i)\\bwidth\\s*=\\s*\"?(\\d+)(?:px)?\"?", RegexOption.IGNORE_CASE).find(attrs)
        val heightAttr = Regex("(?i)\\bheight\\s*=\\s*\"?(\\d+)(?:px)?\"?", RegexOption.IGNORE_CASE).find(attrs)
        val sizeW = size?.groupValues?.get(1)?.toIntOrNull()
        val sizeH = size?.groupValues?.get(2)?.toIntOrNull() ?: sizeW
        val w = widthAttr?.groupValues?.get(1)?.toIntOrNull() ?: sizeW
        val h = heightAttr?.groupValues?.get(1)?.toIntOrNull() ?: sizeH
        return w to h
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

    fun inlineAttachIds(bbcode: String): Set<Long> =
        Regex("\\[attach[^\\]]*\\]\\s*(\\d+)\\s*\\[/attach\\]", RegexOption.IGNORE_CASE)
            .findAll(bbcode)
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .toSet()

    fun stripQuoted(bbcode: String): String = stripQuotes(bbcode)

    fun signatureHtml(bbcode: String?): String {
        val source = bbcode.orEmpty().trim()
        if (source.isEmpty()) return ""
        return renderSigNodes(parseSigNodes(source))
    }

    fun fallbackHtml(bbcode: String): String {
        val escaped = bbcode
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        var html = escaped
        html = html.replace(Regex("\\[b\\]([\\s\\S]*?)\\[/b\\]", RegexOption.IGNORE_CASE), "<b>$1</b>")
        html = html.replace(Regex("\\[i\\]([\\s\\S]*?)\\[/i\\]", RegexOption.IGNORE_CASE), "<i>$1</i>")
        html = html.replace(Regex("\\[u\\]([\\s\\S]*?)\\[/u\\]", RegexOption.IGNORE_CASE), "<u>$1</u>")
        html = html.replace(Regex("\\[s\\]([\\s\\S]*?)\\[/s\\]", RegexOption.IGNORE_CASE), "<s>$1</s>")
        html = html.replace(Regex("\\[url=([^\\]]+)\\]([\\s\\S]*?)\\[/url\\]", RegexOption.IGNORE_CASE), "<a href=\"$1\">$2</a>")
        html = html.replace(Regex("\\[url\\]([\\s\\S]*?)\\[/url\\]", RegexOption.IGNORE_CASE), "<a href=\"$1\">$1</a>")
        html = imageRe.replace(html) { match ->
            val url = match.groupValues[2].trim()
            val (w, h) = parseImageSize(match.groupValues[1])
            val extra = buildString {
                if (w != null && w > 0) append(" data-bb-width=\"$w\"")
                if (h != null && h > 0) append(" data-bb-height=\"$h\"")
            }
            "<img src=\"$url\"$extra />"
        }
        html = html.replace(Regex("\\[quote[^\\]]*\\]", RegexOption.IGNORE_CASE), "<blockquote>")
        html = html.replace(Regex("\\[/quote\\]", RegexOption.IGNORE_CASE), "</blockquote>")
        html = html.replace(Regex("\\[code[^\\]]*\\]", RegexOption.IGNORE_CASE), "<pre>")
        html = html.replace(Regex("\\[/code\\]", RegexOption.IGNORE_CASE), "</pre>")
        html = html.replace(Regex("\\[/(b|i|u|s|color|size|font)\\]", RegexOption.IGNORE_CASE), "")
        html = html.replace(Regex("\\[(color|size|font)=[^\\]]+\\]", RegexOption.IGNORE_CASE), "")
        html = html.replace(Regex("\\[\\*\\](.*?)(?=\\n|$)", RegexOption.MULTILINE), "• $1")
        html = html.replace(Regex("\\[/(list|\\*)\\]", RegexOption.IGNORE_CASE), "")
        html = html.replace(Regex("\\[list[^\\]]*\\]", RegexOption.IGNORE_CASE), "")
        html = html.replace("\n", "<br/>")
        return html
    }
}
