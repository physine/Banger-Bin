package org.schabi.newpipe.music.download

import java.util.Locale

/** Values substituted into a download path template. */
data class DownloadTemplateContext(
    val source: String = "",
    val artist: String = "",
    val album: String = "",
    val title: String = "",
    val playlist: String = "",
    val channel: String = ""
)

/** A template after substitution and sanitisation, without the audio/video extension. */
data class RenderedDownloadPath(
    val directories: List<String>,
    val baseName: String
) {
    /** File name with extension and an optional collision index, kept within the segment limit. */
    fun fileName(extension: String, collisionIndex: Int = 1): String {
        val safeExtension = DownloadPathTemplate.sanitizeExtension(extension)
        val suffix = if (collisionIndex <= 1) "" else " ($collisionIndex)"
        val maxBase = (
            DownloadPathTemplate.MAX_SEGMENT_LENGTH - suffix.length - safeExtension.length - 1
            ).coerceAtLeast(1)
        val base = baseName.take(maxBase).trimEnd().trimEnd('.')
            .ifBlank { "track" } + suffix
        return "$base.$safeExtension"
    }

    /** Path relative to the chosen download root, with extension and an optional collision index. */
    fun relativePath(extension: String, collisionIndex: Int = 1): String =
        (directories + fileName(extension, collisionIndex)).joinToString("/")
}

enum class TemplateError {
    EMPTY,
    NO_PLACEHOLDER,
    UNKNOWN_PLACEHOLDER,
    UNSAFE_SEGMENT
}

/**
 * Renders user-configurable download folder templates such as
 * `{source}/{artist}/{album}/{title}`. Each path segment is sanitised independently, so neither
 * metadata nor a malformed template can introduce path separators, parent segments, reserved
 * Windows names or over-long file names. The extension is appended by [RenderedDownloadPath].
 */
object DownloadPathTemplate {

    const val DEFAULT_AUDIO = "{source}/{artist}/{album}/{title}"
    const val DEFAULT_VIDEO = "{source}/{artist}/{title}"
    const val MAX_SEGMENT_LENGTH = 80

    val allowedPlaceholders = setOf(
        "source",
        "artist",
        "album",
        "title",
        "playlist",
        "channel"
    )

    // Escape BOTH braces: Android's ICU regex rejects an unescaped closing brace here even
    // though desktop JVMs accept the pattern, which made every download fail on device.
    private val placeholder = Regex("\\{([A-Za-z][A-Za-z0-9_]*)\\}")
    private val illegalCharacters = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")
    private val whitespace = Regex("\\s+")
    private val reservedNames = buildSet {
        addAll(listOf("CON", "PRN", "AUX", "NUL"))
        for (number in 1..9) {
            add("COM$number")
            add("LPT$number")
        }
    }

    /** Returns the first problem with [template], or null when it can be saved and rendered. */
    fun validate(template: String): TemplateError? {
        val trimmed = template.trim()
        if (trimmed.isEmpty()) {
            return TemplateError.EMPTY
        }
        val names = placeholder.findAll(trimmed)
            .map { it.groupValues[1].lowercase(Locale.ROOT) }
            .toList()
        if (names.any { it !in allowedPlaceholders }) {
            return TemplateError.UNKNOWN_PLACEHOLDER
        }
        if (names.isEmpty()) {
            return TemplateError.NO_PLACEHOLDER
        }
        val segments = trimmed.replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (segments.isEmpty()) {
            return TemplateError.EMPTY
        }
        if (segments.any { it == "." || it == ".." }) {
            return TemplateError.UNSAFE_SEGMENT
        }
        return null
    }

    /**
     * Renders [template] with [context]. An invalid or empty template falls back to
     * [DEFAULT_AUDIO] so queued downloads never fail or escape the download root because of a bad
     * preference. Unknown placeholders are removed; missing optional values drop their segment.
     */
    fun render(
        template: String,
        context: DownloadTemplateContext
    ): RenderedDownloadPath {
        val effective = if (validate(template) == null) template else DEFAULT_AUDIO
        val values = mapOf(
            "source" to context.source.trim().ifBlank { "Online" },
            "artist" to context.artist.trim().ifBlank { "Unknown artist" },
            "album" to context.album.trim().ifBlank { "Unknown album" },
            "title" to context.title.trim().ifBlank { "Untitled" },
            "playlist" to context.playlist.trim(),
            "channel" to context.channel.trim()
        )
        val segments = splitTemplate(effective).mapNotNull { rawSegment ->
            val replaced = placeholder.replace(rawSegment) { match ->
                values[match.groupValues[1].lowercase(Locale.ROOT)].orEmpty()
            }
            sanitizeSegment(replaced).takeIf { it.isNotEmpty() }
        }
        if (segments.isEmpty()) {
            // The template only contained optionally empty placeholders; fall back predictably.
            return RenderedDownloadPath(listOf("Online"), "Untitled")
        }
        return RenderedDownloadPath(
            directories = segments.dropLast(1),
            baseName = segments.last()
        )
    }

    /** Sanitises one path segment (or a complete file base name). */
    fun sanitizeSegment(raw: String): String {
        val replaced = raw.replace(illegalCharacters, "_").trim()
        if (replaced.isEmpty()) {
            return ""
        }
        var value = replaced.replace(whitespace, " ").trim().trim('.', ' ')
        if (value.isEmpty() || value == "." || value == "..") {
            // The raw value was not blank (e.g. ".."); keep a safe placeholder so a required
            // title/artist segment is not silently removed from the path.
            return "_"
        }
        val baseBeforeDot = value.substringBefore('.').trim().uppercase(Locale.ROOT)
        if (baseBeforeDot in reservedNames) {
            value = "_$value"
        }
        if (value.length > MAX_SEGMENT_LENGTH) {
            value = value.take(MAX_SEGMENT_LENGTH).trimEnd().trimEnd('.')
        }
        return value.ifBlank { "_" }
    }

    fun sanitizeExtension(extension: String): String {
        val cleaned = extension.trim().lowercase(Locale.ROOT)
            .filter { it in 'a'..'z' || it in '0'..'9' }
            .take(5)
        return cleaned.ifBlank { "m4a" }
    }

    private fun splitTemplate(template: String): List<String> =
        template.replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it == "." || it == ".." }
}
