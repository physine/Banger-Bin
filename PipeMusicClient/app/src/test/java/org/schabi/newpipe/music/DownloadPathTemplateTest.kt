package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.music.download.DownloadPathTemplate
import org.schabi.newpipe.music.download.DownloadRuleKeys
import org.schabi.newpipe.music.download.DownloadRuleResolver
import org.schabi.newpipe.music.download.DownloadTemplateContext
import org.schabi.newpipe.music.download.TemplateError

class DownloadPathTemplateTest {

    private val context = DownloadTemplateContext(
        source = "YouTube",
        artist = "Artist",
        album = "Album",
        title = "Title",
        playlist = "Mix",
        channel = "Channel"
    )

    @Test
    fun defaultTemplateOrganisesBySourceArtistAlbumAndTitle() {
        val rendered = DownloadPathTemplate.render(DownloadPathTemplate.DEFAULT_AUDIO, context)

        assertEquals(listOf("YouTube", "Artist", "Album"), rendered.directories)
        assertEquals("Title", rendered.baseName)
        assertEquals("YouTube/Artist/Album/Title.opus", rendered.relativePath("opus"))
    }

    @Test
    fun separateVideoDefaultExistsAndUsesTheSameEngine() {
        assertEquals("{source}/{artist}/{title}", DownloadPathTemplate.DEFAULT_VIDEO)
        assertNull(DownloadPathTemplate.validate(DownloadPathTemplate.DEFAULT_VIDEO))
    }

    @Test
    fun playlistTemplateUsesPlaylistAndDropsMissingOptionalSegments() {
        val rendered = DownloadPathTemplate.render(
            "{playlist}/{artist} - {title}",
            context.copy(playlist = "Road Trip")
        )
        assertEquals("Road Trip/Artist - Title.webm", rendered.relativePath("webm"))

        val withoutPlaylist = DownloadPathTemplate.render(
            "{playlist}/{artist} - {title}",
            context.copy(playlist = "")
        )
        assertEquals(listOf("Artist - Title"), withoutPlaylist.directories + withoutPlaylist.baseName)
    }

    @Test
    fun illegalCharactersReservedNamesAndLongSegmentsAreSanitised() {
        val rendered = DownloadPathTemplate.render(
            "{source}/{artist}/{album}/{title}",
            context.copy(
                artist = "AC/DC: *Live*?",
                album = "CON",
                title = "A".repeat(200)
            )
        )
        assertEquals("AC_DC_ _Live__", rendered.directories[1])
        assertEquals("_CON", rendered.directories[2])
        assertEquals(DownloadPathTemplate.MAX_SEGMENT_LENGTH, rendered.baseName.length)

        val path = rendered.relativePath("mp3")
        assertFalse(path.contains(':'))
        assertFalse(path.contains('?'))
        assertFalse(path.contains('*'))
        assertFalse(path.split('/').any { it == ".." || it == "." })
        assertEquals(4, path.split('/').size)
        val fileName = path.substringAfterLast('/')
        assertEquals(DownloadPathTemplate.MAX_SEGMENT_LENGTH, fileName.length)
        assertEquals(true, fileName.endsWith(".mp3"))
    }

    @Test
    fun pathTraversalInValuesOrTemplateCannotEscapeTheRoot() {
        val metadata = context.copy(artist = "../../etc", title = "..")
        val rendered = DownloadPathTemplate.render("{artist}/{title}", metadata)
        assertEquals(listOf("_.._etc"), rendered.directories)
        assertEquals("_", rendered.baseName)
        assertEquals("_.._etc/_.m4a", rendered.relativePath("m4a"))

        assertEquals(
            TemplateError.UNSAFE_SEGMENT,
            DownloadPathTemplate.validate("{title}/../{artist}")
        )
        // Invalid templates fall back to the default instead of being used.
        val safe = DownloadPathTemplate.render("{title}/../{artist}", context)
        assertEquals("YouTube/Artist/Album/Title.mp3", safe.relativePath("mp3"))
    }

    @Test
    fun templateValidationReportsEachProblem() {
        assertEquals(TemplateError.EMPTY, DownloadPathTemplate.validate("  "))
        assertEquals(TemplateError.NO_PLACEHOLDER, DownloadPathTemplate.validate("music"))
        assertEquals(
            TemplateError.UNKNOWN_PLACEHOLDER,
            DownloadPathTemplate.validate("{artist}/{genre}/{title}")
        )
        assertNull(DownloadPathTemplate.validate("{source}/{artist}/{album}/{title}"))
        assertNull(DownloadPathTemplate.validate("{channel}/{title}"))
        assertNull(DownloadPathTemplate.validate("{playlist}/{artist} - {title}"))
    }

    @Test
    fun missingValuesUseStableFallbacks() {
        val rendered = DownloadPathTemplate.render(
            "{source}/{artist}/{album}/{title}",
            DownloadTemplateContext()
        )
        assertEquals(
            "Online/Unknown artist/Unknown album/Untitled.m4a",
            rendered.relativePath("")
        )
    }

    @Test
    fun collisionSuffixIsAddedBeforeTheExtensionAndStaysWithinLimit() {
        val rendered = DownloadPathTemplate.render("{artist}/{title}", context.copy(title = "A".repeat(100)))

        assertEquals("Artist/Title (2).opus", DownloadPathTemplate.render("{artist}/{title}", context).relativePath("opus", 2))
        val collided = rendered.relativePath("opus", 12)
        val name = collided.substringAfterLast('/')
        assertEquals(true, name.endsWith(" (12).opus"))
        assertEquals(DownloadPathTemplate.MAX_SEGMENT_LENGTH, name.length)
    }

    @Test
    fun rulesPreferPlaylistIdThenPlaylistNameThenChannelThenDefault() {
        val default = "{source}/{artist}/{album}/{title}"
        val rules = mapOf(
            DownloadRuleKeys.playlist(7) to "{playlist}/{title}",
            DownloadRuleKeys.playlistName("Road Trip!") to "by-name/{title}",
            DownloadRuleKeys.channel("  Artist   Name ") to "channel/{title}"
        )

        assertEquals(
            "{playlist}/{title}",
            DownloadRuleResolver.resolve(default, rules, 7, "Road Trip!", "Artist Name")
        )
        assertEquals(
            "by-name/{title}",
            DownloadRuleResolver.resolve(default, rules, 8, "road trip!", "Artist Name")
        )
        assertEquals(
            "channel/{title}",
            DownloadRuleResolver.resolve(default, rules, null, null, "ARTIST NAME")
        )
        assertEquals(
            default,
            DownloadRuleResolver.resolve(default, rules, null, null, "Someone else")
        )
    }

    @Test
    fun invalidOrBlankRulesAreIgnoredAndRuleNameNormalizationIsStable() {
        val default = "{source}/{artist}/{album}/{title}"
        val rules = mapOf(
            DownloadRuleKeys.playlist(1) to " ",
            DownloadRuleKeys.playlist(2) to "{bad}/{title}",
            DownloadRuleKeys.channel("Artist") to "{channel}/{title}"
        )

        assertEquals(default, DownloadRuleResolver.resolve(default, rules, 1, null, null))
        assertEquals(default, DownloadRuleResolver.resolve(default, rules, 2, null, null))
        assertEquals("{channel}/{title}", DownloadRuleResolver.resolve(default, rules, 3, null, "artist"))
    }

    @Test
    fun invalidDefaultFallsBackToBuiltInTemplate() {
        assertEquals(
            "{source}/{artist}/{album}/{title}",
            DownloadRuleResolver.resolve("not a template", emptyMap(), null, null, null)
        )
    }
}
