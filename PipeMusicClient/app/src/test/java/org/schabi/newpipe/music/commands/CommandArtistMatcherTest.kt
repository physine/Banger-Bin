package org.schabi.newpipe.music.commands

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandArtistMatcherTest {

    @Test
    fun `official and topic uploaders match the artist`() {
        assertTrue(CommandArtistMatcher.uploaderMatchesArtist("Frank Ocean", "Frank Ocean"))
        assertTrue(CommandArtistMatcher.uploaderMatchesArtist("Frank Ocean", "Frank Ocean - Topic"))
        assertTrue(CommandArtistMatcher.uploaderMatchesArtist("Frank Ocean", "FrankOceanVEVO"))
        assertTrue(CommandArtistMatcher.uploaderMatchesArtist("The Weeknd", "The Weeknd - Topic"))
        assertTrue(
            CommandArtistMatcher.uploaderMatchesArtist(
                "Tyler, The Creator",
                "Tyler, The Creator - Topic"
            )
        )
    }

    @Test
    fun `fan channels and compilation channels do not match`() {
        assertFalse(CommandArtistMatcher.uploaderMatchesArtist("Frank Ocean", "Top Harmony Hub"))
        assertFalse(CommandArtistMatcher.uploaderMatchesArtist("Drake", "DrakeFanChannel"))
        assertFalse(CommandArtistMatcher.uploaderMatchesArtist("SZA", "Random Music Mixes"))
    }

    @Test
    fun `compilation titles are rejected but normal song titles are kept`() {
        assertTrue(
            CommandArtistMatcher.looksLikeCompilation(
                "Non-Stop Hits of Frank Ocean in 2025 A Playlist"
            )
        )
        assertTrue(CommandArtistMatcher.looksLikeCompilation("Top 10 Frank Ocean Songs"))
        assertTrue(CommandArtistMatcher.looksLikeCompilation("Frank Ocean Greatest Hits"))
        assertTrue(CommandArtistMatcher.looksLikeCompilation("Frank Ocean Full Album"))
        assertFalse(CommandArtistMatcher.looksLikeCompilation("Thinkin Bout You"))
        assertFalse(CommandArtistMatcher.looksLikeCompilation("Best of You"))
        assertFalse(CommandArtistMatcher.looksLikeCompilation("Remix"))
    }

    @Test
    fun `song length and strict artist songs`() {
        assertTrue(CommandArtistMatcher.isSongLength(0))
        assertTrue(CommandArtistMatcher.isSongLength(245))
        assertFalse(CommandArtistMatcher.isSongLength(1432))

        assertTrue(
            CommandArtistMatcher.isArtistSong(
                artist = "Frank Ocean",
                title = "Thinkin Bout You",
                uploader = "Frank Ocean - Topic",
                durationSeconds = 201
            )
        )
        assertFalse(
            CommandArtistMatcher.isArtistSong(
                artist = "Frank Ocean",
                title = "Non-Stop Hits of Frank Ocean in 2025",
                uploader = "Top Harmony Hub",
                durationSeconds = 1432
            )
        )
        assertFalse(
            CommandArtistMatcher.isArtistSong(
                artist = "Frank Ocean",
                title = "Top 10 Frank Ocean Songs",
                uploader = "Frank Ocean - Topic",
                durationSeconds = 600
            )
        )
    }

    @Test
    fun `misheard library artist names are similar`() {
        assertTrue(
            CommandArtistMatcher.compactNameSimilarity("mole grab", "Mallgrab") >= 0.65
        )
        assertTrue(
            CommandArtistMatcher.compactNameSimilarity("all grabs", "Mallgrab") >= 0.65
        )
        assertTrue(
            CommandArtistMatcher.compactNameSimilarity("Mallgrab", "Mallgrab") == 1.0
        )
        assertTrue(
            CommandArtistMatcher.compactNameSimilarity("sad", "SZA") < 0.65
        )
    }

    @Test
    fun `loose fallback needs the artist in the title or uploader and rejects compilations`() {
        assertTrue(
            CommandArtistMatcher.isLooseArtistSong(
                artist = "Frank Ocean",
                title = "Frank Ocean - Thinkin Bout You (Audio)",
                uploader = "Some Label",
                durationSeconds = 201
            )
        )
        assertFalse(
            CommandArtistMatcher.isLooseArtistSong(
                artist = "Frank Ocean",
                title = "Non-Stop Hits of Frank Ocean in 2025",
                uploader = "Top Harmony Hub",
                durationSeconds = 1432
            )
        )
    }
}
