package org.schabi.newpipe.music.enrichment

/** One pending track that missed the cache and needs its text input in an API batch. */
data class EnrichmentBatchCandidate(
    val trackId: Long,
    val hash: String,
    val input: DeepSeekTrackInput
)

/** How candidates collapse into one API request while retaining every destination track. */
data class EnrichmentBatchPlan(
    val apiInputs: List<DeepSeekTrackInput>,
    val hashesByInputId: Map<String, String>,
    val trackIdsByHash: Map<String, List<Long>>
)

/**
 * Pure batch planner. Identical inputs inside one batch are sent to DeepSeek once; the resulting
 * payload is later applied to every track that shares the input hash. This prevents paying twice
 * for duplicates even before the result has reached the cache.
 */
object EnrichmentBatchPlanner {

    fun plan(candidates: List<EnrichmentBatchCandidate>): EnrichmentBatchPlan {
        val apiInputs = ArrayList<DeepSeekTrackInput>()
        val hashesByInputId = HashMap<String, String>()
        val trackIdsByHash = HashMap<String, MutableList<Long>>()
        val seenHashes = HashSet<String>()
        candidates.forEach { candidate ->
            trackIdsByHash.getOrPut(candidate.hash) { ArrayList() }.add(candidate.trackId)
            if (seenHashes.add(candidate.hash)) {
                apiInputs += candidate.input
                hashesByInputId[candidate.input.id] = candidate.hash
            }
        }
        return EnrichmentBatchPlan(
            apiInputs = apiInputs,
            hashesByInputId = hashesByInputId,
            trackIdsByHash = trackIdsByHash
        )
    }
}
