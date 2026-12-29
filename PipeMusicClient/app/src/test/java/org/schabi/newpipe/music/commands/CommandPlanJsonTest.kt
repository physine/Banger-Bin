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
                era = "2016"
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
