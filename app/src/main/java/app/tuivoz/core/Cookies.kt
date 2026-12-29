/** Cookie parsing/filtering helpers shared by WebView profiles and forum proxy auth. */
package app.tuivoz.core

object Cookies {
    fun parse(raw: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        raw.orEmpty().split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) out[key] = value
            }
        }
        return out
    }

    fun header(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    // voz_m (remember-me) is what Cloudflare wants beside xf_* on /t/* via the edge.
    fun forumHeader(raw: String?): String =
        header(parse(raw).filterKeys { it.startsWith("xf_") || it == "voz_m" })
}
