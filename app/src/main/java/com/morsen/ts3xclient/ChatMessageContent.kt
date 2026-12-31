package com.morsen.ts3xclient

internal data class ChatMessageContent(
    val body: String,
    val directImageUrl: String? = null
)

internal object ChatMessageContentParser {
    private val imageExtensions = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "avif")
    private val embeddedImage = Regex("^\\[img]([^\\[\\]]+)\\[/img]$", RegexOption.IGNORE_CASE)
    private val httpsImage = Regex("^https://[^\\s<>\\\"']+$", RegexOption.IGNORE_CASE)

    /** Image links are rendered only when they explicitly contain an HTTPS URL. */
    private fun directImageUrl(raw: String): String? {
        val text = raw.trim().let { embeddedImage.matchEntire(it)?.groupValues?.getOrNull(1) ?: it }
        if (!httpsImage.matches(text)) return null
        val path = text.substringBefore('?').substringBefore('#')
        val extension = path.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return text.takeIf { extension in imageExtensions && it.length <= 4096 }
    }

    fun parse(raw: String): ChatMessageContent {
        val trimmed = raw.trim()
        return ChatMessageContent(trimmed, directImageUrl = directImageUrl(trimmed))
    }
}
