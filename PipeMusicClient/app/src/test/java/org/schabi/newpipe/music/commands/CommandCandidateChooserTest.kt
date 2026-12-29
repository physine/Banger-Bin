package org.schabi.newpipe.music.commands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandCandidateChooserTest {

    private data class Candidate(val title: String, val artist: String)

    private fun choose(candidates: List<Candidate>): List<Candidate>? =
        CommandCandidateChooser.ambiguousGroup(candidates, { it.title }, { it.artist })

    @Test
    fun `same title by different artists yields a choice`() {
        val choice = choose(
            listOf(
                Candidate("Time Flies", "Drake"),
                Candidate("Time Flies", "SZA")
            )
        )
        assertEquals(2, choice?.size)
        assertEquals(listOf("Drake", "SZA"), choice?.map { it.artist })
    }

    @Test
    fun `same artist with different titles is not ambiguous`() {
        assertNull(
            choose(
                listOf(
                    Candidate("Time Flies", "Drake"),
                    Candidate("God's Plan", "Drake")
                )
            )
        )
    }

    @Test
    fun `versions with different titles are not collapsed into a choice`() {
        assertNull(
            choose(
                listOf(
                    Candidate("Time Flies", "Drake"),
                    Candidate("Time Flies (Slowed)", "SZA")
                )
            )
        )
    }

    @Test
    fun `choice is capped at three and one per artist`() {
        val choice = choose(
            listOf(
                Candidate("Humble", "Kendrick Lamar"),
                Candidate("Humble", "Kendrick Lamar"),
                Candidate("Humble", "Artist B"),
                Candidate("Humble", "Artist C"),
                Candidate("Humble", "Artist D")
            )
        )
        assertEquals(3, choice?.size)
        assertEquals(
            listOf("Kendrick Lamar", "Artist B", "Artist C"),
            choice?.map { it.artist }
        )
    }

    @Test
    fun `title decorations are normalized before grouping`() {
        val choice = choose(
            listOf(
                Candidate("Time Flies (Official Video)", "Drake"),
                Candidate("Time Flies", "SZA")
            )
        )
        assertEquals(2, choice?.size)
    }
}
