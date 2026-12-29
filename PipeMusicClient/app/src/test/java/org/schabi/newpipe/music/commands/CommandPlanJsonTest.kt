package org.schabi.newpipe.music.commands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CommandPlanJsonTest {

    @Test
    fun `plan round trips through JSON`() {
        val plan = CommandPlan(
            intent = CommandIntent.MIX,
            params = CommandParams(
                playlistName = "Gym Mix",
                genre = "UK Rap",
                versionTags = listOf("Slowed"),
                excludeVersionTags = listOf("Reverb"),
                durationMinutes = 30,
                trackCount = 12,
                mood = "gym",
                sort = "TOP",
                query = "rainy night",
                rawCommand = "make a 30 minute gym mix",
                excludeRepeats = true,
                lossless = true,
                shuffle = true,
                queueNext = true,
                repeatMode = "ONE",
                volumePercent = 40,
                album = "Views",
                albums = listOf("Konnichiwa", "Ignorance Is Bliss"),
                era = "2016",
                playAfterCreate = true,
                newName = "Cardio",
                newTitle = "New Title",
                newArtist = "New Artist",
                newAlbum = "New Album",
                newGenre = "Hip-Hop",
                newVersionTags = listOf("Live"),
                newFavorite = true
            ),
            requiresConfirmation = true,
            confidence = 0.72f
        )

        val decoded = CommandPlanJson.decode(CommandPlanJson.encode(plan))

        assertEquals(plan, decoded)
    }

    @Test
    fun `ai decoder rejects local-only control intents`() {
        val pause = CommandPlan(
            intent = CommandIntent.PAUSE,
            params = CommandParams(rawCommand = "pause")
        )
        assertNull(CommandPlanJson.decode(CommandPlanJson.encode(pause), aiOnly = true))
        val play = CommandPlan(intent = CommandIntent.PLAY, params = CommandParams(query = "drake"))
        assertNotNull(CommandPlanJson.decode(CommandPlanJson.encode(play), aiOnly = true))
        val deletePlaylist = CommandPlan(
            intent = CommandIntent.DELETE_PLAYLIST,
            params = CommandParams(playlistName = "Gym")
        )
        assertNotNull(CommandPlanJson.decode(CommandPlanJson.encode(deletePlaylist), aiOnly = true))
        val listAlbums = CommandPlan(
            intent = CommandIntent.LIST_ALBUMS,
            params = CommandParams(artist = "Skepta")
        )
        assertNotNull(CommandPlanJson.decode(CommandPlanJson.encode(listAlbums), aiOnly = true))
        val downloadAlbum = CommandPlan(
            intent = CommandIntent.DOWNLOAD_ALBUM,
            params = CommandParams(
                artist = "Skepta",
                albums = listOf("Konnichiwa")
            )
        )
        assertNotNull(CommandPlanJson.decode(CommandPlanJson.encode(downloadAlbum), aiOnly = true))
    }

    @Test
    fun `ai decoder supplies fallback raw command`() {
        val decoded = CommandPlanJson.decode(
            """{"intent":"PLAY","params":{"artist":"Drake"},"requiresConfirmation":false,"confidence":0.9}""",
            fallbackRawCommand = "play drake",
            aiOnly = true
        )
        assertEquals("play drake", decoded?.params?.rawCommand)
        assertFalse(decoded!!.requiresConfirmation)
    }
}
