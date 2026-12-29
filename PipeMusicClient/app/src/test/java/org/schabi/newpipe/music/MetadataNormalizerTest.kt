package org.schabi.newpipe.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.music.data.library.MetadataNormalizer
import org.schabi.newpipe.music.quality.AudioFileFormat

class MetadataNormalizerTest {

    @Test
    fun artistAndGenreKeysUseLowercaseTrimmedWhitespace() {
        assertEquals("the artist", MetadataNormalizer.normalizeName("  The   Artist  "))
        assertEquals("the artist", MetadataNormalizer.normalizeName("THE ARTIST"))
    }

    @Test
    fun titleNormalizationRemovesCommonDecorationsAndPunctuation() {
        assertEquals(
            "song",
            MetadataNormalizer.normalizeTitle("Song (Official Video) [Lyrics]")
        )
        assertEquals("song", MetadataNormalizer.normalizeTitle("Song (Remastered)"))
        assertEquals("dont stop", MetadataNormalizer.normalizeTitle("Don't Stop!"))
    }

    @Test
    fun versionWordsAreNotRemoved() {
        val live = MetadataNormalizer.normalizeTitle("Song (Live)")
        val remix = MetadataNormalizer.normalizeTitle("Song - Remix")
        assertTrue(live.contains("live"))
        assertTrue(remix.contains("remix"))
        assertFalse(live == remix)
    }

    @Test
    fun formatDetectionPrefersLosslessContainersAndCorrectKbps() {
        assertTrue(AudioFileFormat.isLossless("audio/flac", "file:///music/song.flac"))
        assertFalse(AudioFileFormat.isLossless("audio/opus", "file:///music/song.opus"))
        assertEquals("FLAC", AudioFileFormat.codec("audio/flac", null))
        assertEquals("OPUS", AudioFileFormat.codec("audio/opus", null))
        assertEquals("AAC", AudioFileFormat.codec(null, "file:///music/song.m4a"))
        assertEquals(160, AudioFileFormat.bitrateKbps(160_000))
    }
}
