/** Date/number formatting and URL helpers. */
package app.tuivoz.core

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Fmt {
    private val locale = Locale.forLanguageTag("vi-VN")
    private val attachmentUrlRe = Regex("/attachments/(?:[^/?#]*\\.)?(\\d+)/?", RegexOption.IGNORE_CASE)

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
        return shortDate(seconds)
    }

    fun shortDate(seconds: Long): String {
        if (seconds <= 0L) return ""
        val fmt = SimpleDateFormat("d/M/yyyy", locale)
        return fmt.format(Date(unixMillis(seconds)))
    }

    fun fullDate(seconds: Long): String {
        if (seconds <= 0L) return ""
        val fmt = SimpleDateFormat("HH:mm dd/MM/yyyy", locale)
        return fmt.format(Date(unixMillis(seconds)))
    }

    fun postDate(seconds: Long, full: Boolean = false): String {
        if (seconds <= 0L) return ""
        if (full) return fullDate(seconds)
        val age = System.currentTimeMillis() - unixMillis(seconds)
        return if (age < 8L * 24L * 60L * 60L * 1000L) timeAgo(seconds) else fullDate(seconds)
    }

    fun joinDate(seconds: Long, full: Boolean = false): String {
        if (seconds <= 0L) return ""
        val pattern = if (full) "dd/MM/yyyy" else "yyyy"
        val fmt = SimpleDateFormat(pattern, locale)
        return fmt.format(Date(unixMillis(seconds)))
    }

    fun num(value: Int, full: Boolean = false): String {
        if (full) return String.format(Locale.US, "%,d", value)
        val abs = abs(value.toLong())
        return when {
            abs >= 1_000_000 -> "${Math.round(value / 1_000_000.0)}M"
            abs >= 1_000 -> "${Math.round(value / 1_000.0)}K"
            else -> value.toString()
        }
    }

    fun groupedVi(value: Int): String =
        String.format(locale, "%,d", value).replace(',', '.')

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

    fun attachmentIdFromUrl(raw: String): Long? =
        attachmentUrlRe
            .find(raw)
            ?.groupValues
            ?.get(1)
            ?.toLongOrNull()

    fun postImageUrl(apiBase: String, raw: String, proxy: Boolean): String {
        val base = apiBase.trimEnd('/')
        val attach = attachmentIdFromUrl(raw)
        if (attach != null && !raw.contains("data.voz.vn", ignoreCase = true)) {
            return "$base/api/attachment-download?id=$attach&name=x"
        }
        return imageSrc(base, raw, proxy)
    }

    fun isDataImage(url: String): Boolean = url.startsWith("data:image/", ignoreCase = true)

    /** Base64 payload of a `data:image/...;base64,` URL. */
    fun dataImageBase64(url: String): String = url.substringAfter(",", "")

    /** MIME subtype of a `data:image/...;base64,` URL (`png`, `jpeg`, `webp`). */
    fun dataImageSubtype(url: String): String =
        url.substringAfter("data:image/", "").substringBefore(";").substringBefore(",").lowercase()
}
