package org.schabi.newpipe.music.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.music.data.db.TrackEntity

class GenreFilterTest {

    private fun track(id: Long, title: String = "Song $id") = TrackEntity(
        id = id,
        identity = "test|$id",
        type = 1,
        title = title,
        artist = "Artist",
        album = "Album",
        durationMs = 180_000
    )

    private val tracks = listOf(track(1), track(2), track(3))
    private val genresByTrack = mapOf(
        1L to listOf("Hip-Hop", "R&B"),
        2L to listOf("Rock"),
        3L to listOf("hip-hop")
    )

    @Test
    fun optionsOnlyIncludeGenresAttachedToTheListedSongs() {
        assertEquals(
            listOf("Hip-Hop", "R&B", "Rock"),
            genresInTracks(tracks, genresByTrack)
        )
        assertEquals(emptyList<String>(), genresInTracks(tracks, emptyMap()))
        // A genre attached to a track outside this listing must not become an option.
        assertEquals(
            listOf("Hip-Hop", "R&B"),
            genresInTracks(listOf(track(1)), genresByTrack + (9L to listOf("Pop")))
        )
        // A song without genres contributes no option.
        assertEquals(
            listOf("Hip-Hop", "R&B"),
            genresInTracks(listOf(track(1), track(9)), genresByTrack)
        )
    }

    @Test
    fun optionsAreDeduplicatedCaseInsensitivelyAndSorted() {
        val duplicateTracks = listOf(track(1), track(3))
        assertEquals(listOf("Hip-Hop", "R&B"), genresInTracks(duplicateTracks, genresByTrack))
    }

    @Test
    fun optionsAreSortedByListeningFrequencyWithinTheListing() {
        val byPlays = listOf(
            track(1).copy(playCount = 5),
            track(2).copy(playCount = 10),
            track(3).copy(playCount = 2)
        )
        // Hip-Hop = 5 + 2 plays, R&B = 5, Rock = 10.
        assertEquals(
            listOf("Rock", "Hip-Hop", "R&B"),
            genresInTracks(byPlays, genresByTrack)
        )
    }

    @Test
    fun filteringMatchesAnyGenreOnTheSongCaseInsensitively() {
        assertEquals(listOf(1L, 3L), filterTracksByGenre(tracks, genresByTrack, "Hip-Hop").map { it.id })
        assertEquals(listOf(2L), filterTracksByGenre(tracks, genresByTrack, "rock").map { it.id })
        assertEquals(tracks, filterTracksByGenre(tracks, genresByTrack, null))
    }

    @Test
    fun staleSelectionsFallBackToAllGenres() {
        assertEquals("Rock", resolveGenreFilter(listOf("Hip-Hop", "Rock"), "rock"))
        assertNull(resolveGenreFilter(listOf("Hip-Hop", "Rock"), "Classical"))
        assertNull(resolveGenreFilter(emptyList(), "Hip-Hop"))
    }
}
