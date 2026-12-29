package org.schabi.newpipe.music.enrichment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrichmentBatchPlannerTest {

    private fun input(id: String) = DeepSeekTrackInput(
        id = id,
        rawTitle = "Song",
        uploader = "Uploader",
        durationSec = 180L,
        source = "YOUTUBE",
        descriptionSnippet = "",
        embeddedTags = DeepSeekEmbeddedTags()
    )

    @Test
    fun `identical inputs in a batch are sent once but applied to every track`() {
        val first = EnrichmentBatchCandidate(1L, "hash-a", input("1"))
        val second = EnrichmentBatchCandidate(2L, "hash-a", input("2"))
        val plan = EnrichmentBatchPlanner.plan(listOf(first, second))
        assertEquals(1, plan.apiInputs.size)
        assertEquals("1", plan.apiInputs.single().id)
        assertEquals("hash-a", plan.hashesByInputId["1"])
        assertEquals(listOf(1L, 2L), plan.trackIdsByHash["hash-a"])
    }

    @Test
    fun `distinct inputs remain separate requests`() {
        val first = EnrichmentBatchCandidate(1L, "hash-a", input("1"))
        val second = EnrichmentBatchCandidate(2L, "hash-b", input("2"))
        val plan = EnrichmentBatchPlanner.plan(listOf(first, second))
        assertEquals(2, plan.apiInputs.size)
        assertEquals(mapOf("1" to "hash-a", "2" to "hash-b"), plan.hashesByInputId)
        assertEquals(listOf(1L), plan.trackIdsByHash["hash-a"])
        assertEquals(listOf(2L), plan.trackIdsByHash["hash-b"])
    }

    @Test
    fun `empty candidate list produces an empty plan`() {
        val plan = EnrichmentBatchPlanner.plan(emptyList())
        assertTrue(plan.apiInputs.isEmpty())
        assertTrue(plan.hashesByInputId.isEmpty())
        assertTrue(plan.trackIdsByHash.isEmpty())
    }
}
