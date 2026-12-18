/** BBCode helpers copied from TuiVoz web. */
package app.tuivoz.bbcode

import app.tuivoz.core.Post

object BbCode {
    private val quoteRe = Regex("\\[quote(?:=[^\\]]*)?\\][\\s\\S]*?\\[/quote\\]", RegexOption.IGNORE_CASE)
    private val tagRe = Regex("\\[/?[a-z*][^\\]]*\\]", RegexOption.IGNORE_CASE)
    private val quoteDepthRe = Regex("\\[(/?)quote(?:=[^\\]]*)?\\]", RegexOption.IGNORE_CASE)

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

    fun inlineAttachIds(bbcode: String): Set<Long> =
        Regex("\\[attach[^\\]]*\\]\\s*(\\d+)\\s*\\[/attach\\]", RegexOption.IGNORE_CASE)
            .findAll(bbcode)
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .toSet()

    fun stripQuoted(bbcode: String): String = stripQuotes(bbcode)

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
        html = html.replace(Regex("\\[img[^\\]]*\\]([\\s\\S]*?)\\[/img\\]", RegexOption.IGNORE_CASE), "<img src=\"$1\" />")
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
