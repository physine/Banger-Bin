package org.schabi.newpipe.music.commands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandLocalParserTest {

    private val parser = CommandLocalParser()

    private fun plan(text: String): CommandPlan {
        val result = parser.parse(text)
        assertNotNull("Expected a local plan for: $text", result)
        return (result ?: error("no plan")).plan
    }

    @Test
    fun `create artist top songs`() {
        val result = plan("create a playlist of Mallgrab's top songs")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("Mallgrab", result.params.artist)
        assertEquals("TOP", result.params.sort)
        assertEquals(20, result.params.trackCount)
        assertTrue(result.requiresConfirmation)
    }

    @Test
    fun `curly apostrophe artist is normalized`() {
        val result = plan("create a playlist of Mallgrab’s top songs")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("Mallgrab", result.params.artist)
        assertEquals("TOP", result.params.sort)
    }

    @Test
    fun `create playlist from liked songs`() {
        val result = plan("create a playlist from my liked songs")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("LIKED", result.params.sort)
        assertTrue(result.requiresConfirmation)
    }

    @Test
    fun `create playlist from a year and genre`() {
        val result = plan("create a playlist of 2016 hip hop")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("2016", result.params.era)
        assertEquals("Hip-Hop", result.params.genre)
    }

    @Test
    fun `create artist top songs from a year`() {
        val result = plan("create a playlist of Drake's top songs from 2016")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("Drake", result.params.artist)
        assertEquals("2016", result.params.era)
        assertEquals("TOP", result.params.sort)
    }

    @Test
    fun `decade playlist keeps an explicit name`() {
        val result = plan("create a 90s hip hop playlist named Throwback 90s")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("90s", result.params.era)
        assertEquals("Hip-Hop", result.params.genre)
        assertEquals("Throwback 90s", result.params.playlistName)
    }

    @Test
    fun `requested artist top songs version is kept`() {
        val result = plan("create a playlist of Drake's top songs only slowed")
        assertEquals(CommandIntent.CREATE_PLAYLIST, result.intent)
        assertEquals("Drake", result.params.artist)
        assertEquals(listOf("Slowed"), result.params.versionTags)
    }

    @Test
    fun `gym mix with duration and excluded versions`() {
        val result = plan("make a 30-minute gym mix, no slowed")
        assertEquals(CommandIntent.MIX, result.intent)
        assertEquals("gym", result.params.mood)
        assertEquals(30, result.params.durationMinutes)
        assertTrue(result.params.excludeVersionTags.contains("Slowed"))
        assertTrue(result.requiresConfirmation)
    }

    @Test
    fun `requested mix version is kept`() {
        val result = plan("make a slowed gym mix")
        assertEquals(CommandIntent.MIX, result.intent)
        assertEquals(listOf("Slowed"), result.params.versionTags)
        assertTrue(result.params.excludeVersionTags.isEmpty())
    }

    @Test
    fun `play artist title and slowed version`() {
        val result = plan("play drake time flies slowed")
        assertEquals(CommandIntent.PLAY, result.intent)
        assertEquals("drake time flies", result.params.query)
        assertEquals("drake", result.params.artist)
        assertEquals("time flies", result.params.title)
        assertEquals(listOf("Slowed"), result.params.versionTags)
        assertFalse(result.requiresConfirmation)
    }

    @Test
    fun `play an album with an explicit source`() {
        val result = plan("play the album Views on local")
        assertEquals(CommandIntent.PLAY, result.intent)
        assertEquals("Views", result.params.album)
        assertEquals("Views", result.params.query)
        assertEquals("LOCAL", result.params.source)
    }

    @Test
    fun `play a genre target`() {
        val result = plan("play UK rap")
        assertEquals(CommandIntent.PLAY, result.intent)
        assertEquals("UK Rap", result.params.genre)
    }

    @Test
    fun `bin this and download lossless is a combined confirm command`() {
        val result = plan("bin this and download the flac")
        assertEquals(CommandIntent.BIN_TRACK, result.intent)
        assertEquals("current", result.params.query)
        assertTrue(result.params.lossless)
        assertTrue(result.requiresConfirmation)
    }

    @Test
    fun `show my flac tracks`() {
        val result = plan("show my flac tracks")
        assertEquals(CommandIntent.FILTER_LIBRARY, result.intent)
        assertEquals("lossless", result.params.query)
    }

    @Test
    fun `radio from this song`() {
        val result = plan("radio from this song")
        assertEquals(CommandIntent.RADIO, result.intent)
        assertEquals("current", result.params.query)
    }

    @Test
    fun `local playback controls`() {
        assertEquals(CommandIntent.PAUSE, plan("pause").intent)
        assertEquals(CommandIntent.RESUME, plan("resume").intent)
        assertEquals(CommandIntent.NEXT, plan("next").intent)
        assertEquals(CommandIntent.PREVIOUS, plan("previous").intent)
        assertEquals(CommandIntent.STOP, plan("stop").intent)
        assertEquals(CommandIntent.LIKE, plan("like this").intent)
        assertEquals(CommandIntent.UNLIKE, plan("unlike").intent)
        val clear = plan("clear the queue")
        assertEquals(CommandIntent.CLEAR_QUEUE, clear.intent)
        assertTrue(clear.requiresConfirmation)
    }

    @Test
    fun `volume mute shuffle repeat and sleep timer`() {
        assertEquals(40, plan("volume 40").params.volumePercent)
        assertEquals("on", plan("mute").params.query)
        assertEquals("off", plan("unmute").params.query)
        assertEquals("on", plan("shuffle").params.query)
        assertEquals("ONE", plan("repeat one").params.repeatMode)
        assertEquals(30, plan("sleep timer 30 minutes").params.durationMinutes)
        assertEquals(0, plan("cancel sleep timer").params.durationMinutes)
    }

    @Test
    fun `queue next and add to queue`() {
        val next = plan("play next drake slowed")
        assertEquals(CommandIntent.QUEUE, next.intent)
        assertTrue(next.params.queueNext)
        assertEquals(listOf("Slowed"), next.params.versionTags)

        val add = plan("add drake to queue")
        assertEquals(CommandIntent.QUEUE, add.intent)
        assertEquals("drake", add.params.query)
        assertFalse(add.params.queueNext)

        val sourced = plan("play next drake on soundcloud")
        assertEquals("drake", sourced.params.query)
        assertEquals("SOUNDCLOUD", sourced.params.source)
    }

    @Test
    fun `search local and online`() {
        val local = plan("search local for drake")
        assertEquals(CommandIntent.SEARCH, local.intent)
        assertEquals("drake", local.params.query)
        assertEquals("LOCAL", local.params.source)

        val online = plan("search drake time flies on soundcloud")
        assertEquals(CommandIntent.SEARCH, online.intent)
        assertEquals("drake time flies", online.params.query)
        assertEquals("SOUNDCLOUD", online.params.source)
    }

    @Test
    fun `tag genre and version`() {
        val genre = plan("set genre of this track to Hip-Hop")
        assertEquals(CommandIntent.TAG, genre.intent)
        assertEquals("Hip-Hop", genre.params.genre)

        val version = plan("mark version as Live")
        assertEquals(CommandIntent.TAG, version.intent)
        assertTrue(version.params.versionTags.contains("Live"))
    }

    @Test
    fun `standalone library filters`() {
        assertEquals(
            "lossless",
            plan("show only flac").params.query
        )
        assertEquals(
            "missing genre",
            plan("missing genre").params.query
        )
        assertEquals(
            "downloaded 7 days",
            plan("downloaded last week").params.query
        )
        assertEquals(
            "artists not played 90 days",
            plan("artists I haven't played in 3 months").params.query
        )
    }

    @Test
    fun `no repeats is extracted for a mix`() {
        val result = plan("make a 30-minute gym mix, no repeats, no slowed")
        assertTrue(result.params.excludeRepeats)
        assertTrue(result.params.excludeVersionTags.contains("Slowed"))
    }

    @Test
    fun `unknown text is left for the ai planner`() {
        assertEquals(null, parser.parse("make my library feel like a rainy Tuesday"))
    }
}
