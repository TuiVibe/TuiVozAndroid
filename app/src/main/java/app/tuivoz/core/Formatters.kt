/** Date/number formatting and URL helpers. */
package app.tuivoz.core

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Fmt {
    private val locale = Locale("vi", "VN")

    fun unixMillis(seconds: Long): Long = if (seconds > 10_000_000_000L) seconds else seconds * 1000L

    fun timeAgo(seconds: Long, full: Boolean = false): String {
        if (seconds <= 0L) return ""
        val millis = unixMillis(seconds)
        val diff = (System.currentTimeMillis() - millis) / 1000L
        if (full) return fullDate(seconds)
        if (diff < 60) return "vừa xong"
        if (diff < 3600) return "${diff / 60} phút trước"
        if (diff < 86400) return "${diff / 3600} giờ trước"
        if (diff < 86400 * 30) return "${diff / 86400} ngày trước"
        if (diff < 86400 * 365) return "${diff / (86400 * 30)} tháng trước"
        return "${diff / (86400 * 365)} năm trước"
    }

    fun fullDate(seconds: Long): String {
        if (seconds <= 0L) return ""
        val fmt = SimpleDateFormat("HH:mm dd/MM/yyyy", locale)
        return fmt.format(Date(unixMillis(seconds)))
    }

    fun joinDate(seconds: Long): String {
        if (seconds <= 0L) return ""
        val fmt = SimpleDateFormat("MM/yyyy", locale)
        return fmt.format(Date(unixMillis(seconds)))
    }

    fun num(value: Int, full: Boolean = false): String {
        if (full) return String.format(locale, "%,d", value).replace(',', '.')
        val abs = abs(value)
        return when {
            abs >= 1_000_000 -> String.format(locale, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
            abs >= 1_000 -> String.format(locale, "%.1fK", value / 1_000.0).replace(".0K", "K")
            else -> value.toString()
        }
    }

    fun fileSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(locale, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(locale, "%.1f KB", bytes / 1024.0)
        bytes > 0L -> "$bytes B"
        else -> ""
    }

    fun avatarUrl(url: String?, baseUrl: String = "https://voz.vn"): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> baseUrl.trimEnd('/') + raw
            else -> baseUrl.trimEnd('/') + "/" + raw
        }
    }

    fun attachmentViewUrl(apiBase: String, attachment: Attachment, inline: Boolean = false): String {
        val base = apiBase.trimEnd('/')
        return if (inline) "$base/api/attachment-download?id=${attachment.attachmentId}&name=x"
        else "$base/api/attachment-download?id=${attachment.attachmentId}"
    }

    fun imageProxyUrl(apiBase: String, original: String): String {
        val base = apiBase.trimEnd('/')
        return "$base/api/image-download?url=${Uri.encode(original)}"
    }

    fun normalizeImageUrl(apiBase: String, raw: String): String {
        val base = apiBase.trimEnd('/')
        val value = raw.trim()
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("/api/") || value.startsWith("/forum/") -> base + value
            value.startsWith("/") -> "https://voz.vn$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> value
        }
    }

    fun imageSrc(apiBase: String, raw: String, proxy: Boolean): String {
        val resolved = normalizeImageUrl(apiBase, raw)
        if (!proxy) return resolved
        if (!resolved.startsWith("https://") && !resolved.startsWith("http://")) return resolved
        val base = apiBase.trimEnd('/')
        if (resolved.startsWith("$base/")) return resolved
        if (resolved.contains("/api/image-download?") || resolved.contains("/api/attachment-download?")) return resolved
        return imageProxyUrl(base, resolved)
    }

    fun forumPath(url: String): String {
        return try {
            val uri = Uri.parse(url)
            uri.path ?: url
        } catch (_: Exception) {
            url
        }
    }
}
